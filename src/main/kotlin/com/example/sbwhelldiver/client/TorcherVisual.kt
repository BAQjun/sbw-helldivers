package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.FlameClock
import com.example.sbwhelldiver.entity.GunPack
import com.example.sbwhelldiver.network.TorcherPacket
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.phys.Vec3

internal object TorcherVisual {
    fun receive(message: TorcherPacket) {
        val shooter = Minecraft.getInstance().level?.getEntity(message.entityId) as? LivingEntity ?: return
        val direction = message.direction.normalize()
        val side = Vec3(-direction.z, 0.0, direction.x).normalize()
        val muzzle = shooter.eyePosition.add(direction.scale(.55))
            .add(side.scale(if (shooter.mainArm == HumanoidArm.RIGHT) .22 else -.22)).add(0.0, -.2, 0.0)
        FlameJetVisual.tick(shooter, FlameClock.State.SPRAYING, muzzle, direction, GunPack.TORCH_RANGE)
    }
}
