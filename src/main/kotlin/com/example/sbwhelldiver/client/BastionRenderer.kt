package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.BastionEntity
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.util.Mth

class BastionRenderer(context: EntityRendererProvider.Context) : EntityRenderer<BastionEntity>(context) {
    override fun getTextureLocation(entity: BastionEntity) = BeaconModel.WHITE
    override fun render(entity: BastionEntity, yaw: Float, t: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val model = if (entity.storm) "storm" else "bastion"
        fun draw(node: String) = MachineMesh.drawNode(model,node,pose,buffers,light)
        pose.pushPose()
        pose.translate(0.0,entity.rotateOffsetHeight,0.0)
        pose.mulPose(Axis.YP.rotationDegrees(-entity.getYaw(t)))
        pose.mulPose(Axis.XP.rotationDegrees(entity.getPitch(t)))
        pose.mulPose(Axis.ZP.rotationDegrees(entity.getRoll(t)))
        pose.translate(0.0,-entity.rotateOffsetHeight,0.0)
        draw("hull")
        MachineMesh.drawNode(model,"bastion_lamps_armed_light",pose,buffers,light,
            armedGlow = entity.lightsOn && !entity.isWreck && !ShaderPackCompat.shadowPass())
        pose.pushPose()
        pose.translate(0.0,BastionEntity.PIVOT_Y,BastionEntity.PIVOT_Z)
        pose.mulPose(Axis.YP.rotationDegrees(-entity.traverse(t)))
        pose.mulPose(Axis.XP.rotationDegrees(entity.elevation(t)))
        pose.translate(0.0,-BastionEntity.PIVOT_Y,-BastionEntity.PIVOT_Z)
        draw("elevation")
        if (entity.storm) {
            val y = BastionEntity.PIVOT_Y + BastionEntity.ROTOR_Y
            for (side in intArrayOf(-1,1)) {
                val x = side * BastionEntity.ROTOR_X
                pose.pushPose()
                pose.translate(x,y,0.0)
                val bankAngle = entity.rotorAngle(t) - (if (side > 0) 60f else 0f)
                pose.mulPose(Axis.ZP.rotationDegrees(side * bankAngle))
                pose.translate(-x,-y,0.0)
                draw(if (side < 0) "barrel1" else "barrel2")
                pose.popPose()
            }
        } else {
            pose.translate(0.0, 0.0, -entity.barrelRecoil(t))
            draw("barrel")
        }
        pose.popPose()
        for (i in 0..1) {
            pose.pushPose()
            pose.translate(0.0,3.16,-3.27)
            pose.mulPose(Axis.XP.rotationDegrees(-108f*entity.opening(i,t)))
            pose.translate(0.0,-3.16,3.27)
            draw(if (i == 0) "left_hatch" else "right_hatch")
            pose.popPose()
            val side = if (i == 0) "l_wheel_" else "r_wheel_"
            val angle = Mth.lerp(t,entity.lastWheelAngle[i],entity.wheelAngle[i])
            // 64 pixels per shoe on a 1024px atlas. Keep the return strand in phase.
            val phase = (1f - (angle / (114.59f * .19f)) % 1f) % 1f
            MachineMesh.drawNode(model,"bastion_track_"+side.first(),pose,buffers,light,trackU = phase / 16f)
            fun wheel(name: String, y: Double, z: Double) {
                pose.pushPose()
                pose.translate(0.0,y,z)
                pose.mulPose(Axis.XP.rotationDegrees(angle * when (name) { "front" -> .5f/.318f; "back" -> .5f/.45f; else -> 1f }))
                pose.translate(0.0,-y,-z)
                draw(side+name)
                pose.popPose()
            }
            for (j in 1..6) wheel("0${j}_rotate",.511,2.53-(j-1)*1.08)
            wheel("front",1.318,3.444)
            wheel("back",1.24,-3.645)
        }
        pose.popPose()
        super.render(entity,yaw,t,pose,buffers,light)
    }
}
