package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.FlameClock
import com.example.sbwhelldiver.entity.GunPack
import com.example.sbwhelldiver.network.TorcherPacket
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.phys.Vec3

internal object TorcherVisual {
    private data class Anchor(val tick: Int, val offset: Vec3, val first: Boolean)
    private val anchors = java.util.WeakHashMap<LivingEntity, Anchor>()

    @JvmStatic fun firstPerson(offset: org.joml.Vector3f) {
        val mc = Minecraft.getInstance()
        val shooter = mc.player ?: return
        if (!mc.options.cameraType.isFirstPerson || !offset.isFinite || offset.lengthSquared() < .001f) return
        // TaCZ has already compensated for the difference between hand and world FOV.
        anchors[shooter] = Anchor(shooter.tickCount, Vec3(offset), true)
    }

    @JvmStatic fun thirdPerson(shooter: LivingEntity, pose: org.joml.Matrix4f) {
        val mc = Minecraft.getInstance()
        if (shooter === mc.player && mc.options.cameraType.isFirstPerson) return
        val offset = Vec3(pose.m30().toDouble(), pose.m31().toDouble(), pose.m32().toDouble()).subtract(shooter.eyePosition)
        if (offset.lengthSqr() < 9.0) anchors[shooter] = Anchor(shooter.tickCount, offset, false)
    }

    fun receive(message: TorcherPacket) {
        val mc = Minecraft.getInstance()
        val shooter = mc.level?.getEntity(message.entityId) as? LivingEntity ?: return
        val direction = message.direction.normalize()
        val first = shooter === mc.player && mc.options.cameraType.isFirstPerson
        val anchor = anchors[shooter]?.takeIf { it.first == first && shooter.tickCount - it.tick in 0..2 }
        val muzzle = when {
            anchor == null -> {
                val side = Vec3(-direction.z, 0.0, direction.x).normalize()
                shooter.eyePosition.add(direction.scale(1.15))
                    .add(side.scale(if (shooter.mainArm == HumanoidArm.RIGHT) .22 else -.22)).add(0.0, -.2, 0.0)
            }
            first -> {
                val camera = mc.gameRenderer.mainCamera
                camera.position.add(Vec3(anchor.offset.toVector3f().rotate(camera.rotation())))
            }
            else -> shooter.eyePosition.add(anchor.offset)
        }
        val axis = shooter.eyePosition.add(direction.scale(GunPack.TORCH_RANGE)).subtract(muzzle).normalize()
        FlameJetVisual.tick(shooter, FlameClock.State.SPRAYING, muzzle, axis, GunPack.TORCH_RANGE)
    }
}
