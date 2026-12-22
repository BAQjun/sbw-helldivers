package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.PatriotEntity
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import kotlin.math.*

class PatriotRenderer(context: EntityRendererProvider.Context) : EntityRenderer<PatriotEntity>(context) {
    override fun getTextureLocation(entity: PatriotEntity) = BeaconModel.WHITE
    override fun render(entity: PatriotEntity, yaw: Float, t: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val mesh = if (entity.emancipator) "emancipator" else "patriot"
        fun draw(name: String) = MachineMesh.drawNode(mesh,name,pose,buffers,light)
        val gait = entity.gait
        val seat = entity.seatMotion
        val sway = seat.sample(0,t)
        val bob = gait.sample(0,t) + seat.sample(1,t)
        val lean = gait.lean(t) + seat.sample(2,t)
        val tilt = seat.sample(3,t).toFloat()
        pose.pushPose()
        pose.mulPose(Axis.YP.rotationDegrees(-entity.getYaw(t)))
        pose.pushPose()
        pose.translate(sway,bob,lean)
        pose.translate(0.0,2.126,-.619)
        pose.mulPose(Axis.XP.rotationDegrees(tilt))
        pose.translate(0.0,-2.126,.619)
        // The closed exterior shell has no interior viewing port.
        val mc = net.minecraft.client.Minecraft.getInstance()
        val cockpit = mc.player?.vehicle === entity && mc.options.cameraType.isFirstPerson && !ShaderPackCompat.shadowPass()
        if (!cockpit) {
            draw("hull")
            MachineMesh.drawNode(mesh,"patriot_lamps_armed_light",pose,buffers,light,
                armedGlow = !entity.isWreck && !ShaderPackCompat.shadowPass())
        }
        pose.translate(0.0,3.28,-.43)
        pose.mulPose(Axis.XP.rotationDegrees(entity.pitchAt(t) * (1f - tilt / 16.17f).coerceIn(0f,1f)))
        pose.translate(0.0,-3.28,.43)
        fun barrels(first: Int) {
            for (i in first..first+1) {
                // One shot drives both ends of the same tube, including in the shadow pass.
                val travel = entity.barrelTravel(i, t)
                pose.pushPose()
                pose.translate(0.0, 0.0, -travel * (if (cockpit) 1.0 else 1.5))
                draw("cannon_$i")
                pose.popPose()
                pose.pushPose()
                pose.translate(0.0, 0.0, -travel * .75)
                draw("breech_$i")
                pose.popPose()
            }
        }
        if (entity.limb(0)>0) {
            draw("launcher")
            if (entity.emancipator) barrels(0) else for (i in 1..entity.rockets) draw("muzzle_"+i.toString().padStart(2,'0')+"_scale")
        }
        if (entity.limb(1)>0) {
            draw("gun")
            if (entity.emancipator) barrels(2) else {
                pose.translate(-1.38,2.75,0.0)
                pose.mulPose(Axis.ZP.rotationDegrees(entity.rotor(t)))
                pose.translate(1.38,-2.75,0.0)
                draw("spin")
            }
        }
        pose.popPose()

        fun segment(node: String, a: Vec3, b: Vec3, start: Vec3, end: Vec3) {
            val base = b.subtract(a)
            val dir = end.subtract(start)
            pose.pushPose()
            pose.translate(start.x,start.y,start.z)
            pose.mulPose(Quaternionf().rotationTo(base.toVector3f(),dir.toVector3f()))
            pose.translate(-a.x,-a.y,-a.z)
            draw(node)
            pose.popPose()
        }
        for (side in 0..1) {
            if (entity.limb(2+side)<=0) continue
            val name = if (side==0) "L" else "R"
            val x = if (side==0) .867 else -.867
            val j = 1+3*side
            val hip = Vec3(x,2.126,-.619)
            val joint = Vec3(x,1.34,-.03)
            val ankle = Vec3(x,.22,0.0)
            val start = hip.add(sway,bob,lean)
            val end = Vec3(gait.sample(j,t) + seat.sample(j+3,t),
                .22 + gait.sample(j+1,t) + seat.sample(j+4,t),
                gait.sample(j+2,t) + seat.sample(j+5,t))
            val axis = end.subtract(start).normalize()
            val bend = Vec3(0.0,axis.z,-axis.y).normalize()
            val a = hip.distanceTo(joint)
            val b = joint.distanceTo(ankle)
            val length = start.distanceTo(end).coerceIn(abs(a-b)+.001,a+b-.001)
            val along = (a*a-b*b+length*length)/(2*length)
            val knee = start.add(axis.scale(along)).add(bend.scale(sqrt(max(0.0,a*a-along*along))))
            val foot = start.add(axis.scale(length))
            segment(name+"thigh",hip,joint,start,knee)
            segment(name+"shin",joint,ankle,knee,foot)
            pose.pushPose()
            pose.translate(foot.x-x,foot.y-.22,foot.z)
            draw(name+"foot")
            pose.popPose()
        }
        pose.popPose()
    }
}
