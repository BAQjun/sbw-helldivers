package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.BastionEntity
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.ViewportEvent
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import kotlin.math.sin

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object BastionCameraShake {
    private const val DURATION_TICKS = 9.0

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun camera(event: ViewportEvent.ComputeCameraAngles) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        if (event.camera.entity !== player || minecraft.options.cameraType.isFirstPerson) return
        val tank = player.vehicle as? BastionEntity ?: return
        val age = tank.ticksSinceCannonFire(event.partialTick)
        val strength = strengthAt(age)
        if (strength == 0.0) return

        val rotation = nudgeAngles(event.yaw, event.pitch, age, strength)
        event.yaw = rotation.x
        event.pitch = rotation.y
        event.roll += (sin(age * 1.35) * 2.4 * strength).toFloat()
    }

    // SBW installs a separate seat camera in first person. Apply the recoil to
    // that camera before the world is rendered, without changing the player's aim.
    internal fun seatRotation(tank: BastionEntity, partialTick: Float, yaw: Float, pitch: Float): Vec2 {
        val age = tank.ticksSinceCannonFire(partialTick.toDouble())
        val strength = strengthAt(age)
        return if (strength == 0.0) Vec2(yaw, pitch) else nudgeAngles(yaw, pitch, age, strength)
    }

    internal fun seatPosition(tank: BastionEntity, partialTick: Float, position: Vec3, look: Vec3): Vec3 {
        val age = tank.ticksSinceCannonFire(partialTick.toDouble())
        val strength = strengthAt(age)
        if (strength == 0.0) return position

        val kick = sin(age * 1.35) * strength
        return position.add(look.scale(-0.12 * kick)).add(0.0, 0.045 * kick, 0.0)
    }

    private fun strengthAt(age: Double): Double {
        if (age !in 0.0..<DURATION_TICKS) return 0.0
        val remaining = 1.0 - age / DURATION_TICKS
        return remaining * remaining * Minecraft.getInstance().options.screenEffectScale().get()
    }

    private fun nudgeAngles(yaw: Float, pitch: Float, age: Double, strength: Double) = Vec2(
        yaw + (sin(age * 1.90) * 1.8 * strength).toFloat(),
        (pitch - (sin(age * 1.65) * 6.0 * strength).toFloat()).coerceIn(-90f, 90f)
    )
}
