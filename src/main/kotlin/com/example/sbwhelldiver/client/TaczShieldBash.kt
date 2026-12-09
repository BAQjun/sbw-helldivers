package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.BallisticShield
import net.minecraft.client.Minecraft
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.ViewportEvent
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.cos

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object TaczShieldBash {
    private const val END_TICK = 11.5
    private const val IMPACT_TICK = 4.6

    private data class Swing(val start: Long, val gun: Item, val animation: ShieldPoseSettings.BashPose)

    internal class Pose(
        val windup: Float,
        val strike: Float,
        val jolt: Float,
        val animation: ShieldPoseSettings.BashPose
    ) {
        fun moveFirstPerson(position: Vector3f, rotation: Vector3f, lift: Float) {
            val from = animation.firstWindupPosition
            val to = animation.firstStrikePosition
            position.add(
                (from.x * windup + to.x * strike) * (1f - .84f * lift),
                (from.y * windup + to.y * strike) * (1f - .85f * lift),
                from.z * windup + to.z * strike + .026f * jolt
            )
            val fromAngle = animation.firstWindupRotation
            val toAngle = animation.firstStrikeRotation
            rotation.add(
                fromAngle.x * windup + toAngle.x * strike + 5f * jolt,
                fromAngle.y * windup + toAngle.y * strike * (1f - .8f * lift),
                fromAngle.z * windup + toAngle.z * strike
            )
        }

        fun moveThirdPerson(arm: ModelPart, lift: Float, carried: Float) {
            val from = animation.thirdWindupPosition
            val to = animation.thirdStrikePosition
            arm.x += (from.x * windup + to.x * strike) * carried
            arm.y += (from.y * windup + to.y * strike) * carried
            arm.z += (from.z * windup + to.z * strike + .35f * jolt) * carried
            val fromAngle = animation.thirdWindupRotation
            val toAngle = animation.thirdStrikeRotation
            arm.xRot += (fromAngle.x * windup + toAngle.x * strike * (1f - .65f / .97f * lift) + .08f * jolt) * carried
            arm.yRot += (fromAngle.y * windup + toAngle.y * strike) * carried
            arm.zRot += (fromAngle.z * windup + toAngle.z * strike) * carried
        }
    }

    private val swings = WeakHashMap<AbstractClientPlayer, Swing>()

    @JvmStatic
    fun startLocal(player: LocalPlayer): Boolean = start(player)

    @JvmStatic
    fun startRemote(player: Player) {
        if (player is AbstractClientPlayer && player !is LocalPlayer) start(player)
    }

    private fun start(player: AbstractClientPlayer): Boolean {
        if (!eligible(player)) return false
        swings[player] = Swing(player.level().gameTime, player.mainHandItem.item, ShieldPoseSettings.get().ballisticBash)
        return true
    }

    private fun eligible(player: AbstractClientPlayer): Boolean =
        player.isAlive && !player.isSpectator && !player.isInvisible && BallisticShield.canAim(player)

    internal fun sample(player: AbstractClientPlayer, partial: Double): Pose? {
        val swing = swings[player] ?: return null
        val elapsed = player.level().gameTime - swing.start + partial
        val age = elapsed * END_TICK / (swing.animation.duration * 20.0)
        if (age < 0.0 || age >= END_TICK || player.mainHandItem.item !== swing.gun || !eligible(player)) {
            swings.remove(player)
            return null
        }

        // Pull back, drive the shield forward, hold briefly at impact, then recover.
        val windup = ramp(age, 0.0, 2.3) * (1f - ramp(age, 2.3, 4.2))
        val strike = ramp(age, 2.3, IMPACT_TICK) * (1f - ramp(age, 5.8, END_TICK))
        val impact = ramp(age, 4.1, IMPACT_TICK) * (1f - ramp(age, IMPACT_TICK, 9.5))
        val jolt = impact * cos((age - IMPACT_TICK) * 1.8).toFloat()
        return Pose(windup, strike, jolt, swing.animation)
    }

    private fun ramp(age: Double, from: Double, to: Double): Float {
        val progress = ((age - from) / (to - from)).coerceIn(0.0, 1.0).toFloat()
        return progress * progress * (3f - 2f * progress)
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun camera(event: ViewportEvent.ComputeCameraAngles) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (!mc.options.cameraType.isFirstPerson || event.camera.entity !== player) return

        val bash = sample(player, event.partialTick) ?: return
        val shake = bash.animation.cameraShake
        event.pitch += (1.2f * bash.windup - 1.4f * bash.strike + 2.0f * bash.jolt) * shake
        event.yaw -= (.7f * bash.strike + .6f * bash.jolt) * shake
        event.roll += (1.4f * bash.windup - 1.2f * bash.strike + .75f * bash.jolt) * shake
    }
}
