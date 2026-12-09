package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.item.BallisticShield
import com.example.sbwhelldiver.item.BallisticShieldItem
import com.example.sbwhelldiver.item.DirectionalShield
import com.example.sbwhelldiver.item.DirectionalShieldItem
import com.example.sbwhelldiver.item.HandheldShields
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Item
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.sin

/** A held shield remains drawable while it is moving out of the hand. */
internal object ShieldCarryMotion {
    data class Held(val item: Item, val hand: InteractionHand, val slot: Int) {
        val directional get() = item is DirectionalShieldItem
        val mainHand get() = hand == InteractionHand.MAIN_HAND
        val drawTicks get() = (if (mainHand) 6.0 else 7.0) + if (directional) 0.0 else 1.0
        val stowTicks get() = (if (mainHand) 4.0 else 5.0) + if (directional) 0.0 else 1.0
    }

    enum class Mount { HAND, GUN_ARM, BACK, HIDDEN }

    data class Sample(val held: Held, val carried: Float, val equipped: Boolean, val mount: Mount) {
        val arc get() = 4f * carried * (1f - carried)
        val ready get() = equipped && carried == 1f
    }

    private class Motion {
        private var drawn: Held? = null
        private var drawnMount = Mount.HIDDEN
        private var target: Held? = null
        private var travel = 0.0
        private var lastTime = Double.NaN

        fun sample(next: Held?, nextMount: Mount, now: Double): Sample? {
            if (now < lastTime - 2.0) {
                drawn = null
                target = null
                travel = 0.0
                lastTime = Double.NaN
            }
            val elapsed = if (next == target && now >= lastTime) now - lastTime else 0.0
            target = next
            if (lastTime.isNaN() || now > lastTime) lastTime = now

            val current = drawn
            var drawTime = elapsed
            if (current != null && current != target) {
                val timeToStow = travel * current.stowTicks
                travel = (travel - elapsed / current.stowTicks).coerceAtLeast(0.0)
                if (travel > 0.0) return Sample(current, ease(travel), false, drawnMount)
                drawn = null
                drawTime = (elapsed - timeToStow).coerceAtLeast(0.0)
            }

            val holding = target ?: return null
            drawn = holding
            drawnMount = nextMount
            travel = (travel + drawTime / holding.drawTicks).coerceAtMost(1.0)
            return Sample(holding, ease(travel), true, drawnMount)
        }

        private fun ease(t: Double): Float = (t * t * (3.0 - 2.0 * t)).toFloat()
    }

    private val motions = WeakHashMap<AbstractClientPlayer, Motion>()

    fun sample(player: AbstractClientPlayer, partial: Float): Sample? {
        if (player.isInvisible || !player.isAlive || player.isSpectator || player.isPassenger) {
            motions.remove(player)
            return null
        }
        val hand = HandheldShields.hand(player)
        val requested = hand?.let {
            val item = player.getItemInHand(it).item
            if (item !is DirectionalShieldItem && item !is BallisticShieldItem) return@let null
            // Hotbar selection is only part of the main-hand identity.
            val slot = if (it == InteractionHand.MAIN_HAND && player is LocalPlayer) player.inventory.selected else -1
            Held(item, it, slot)
        }
        if (requested == null && player !in motions) return null
        val time = player.level().gameTime + partial.coerceIn(0f, 1f).toDouble()
        val mount = when {
            requested == null -> Mount.HIDDEN
            requested.directional -> if (!DirectionalShield.holdingGun(player) || DirectionalShield.canAim(player)) {
                Mount.HAND
            } else Mount.GUN_ARM
            BallisticShield.onBack(player) != null -> Mount.BACK
            BallisticShield.canAim(player) || !DirectionalShield.holdingGun(player) -> Mount.HAND
            else -> Mount.HIDDEN
        }
        val sample = motions.getOrPut(player, ::Motion).sample(requested, mount, time)
        if (sample == null) motions.remove(player)
        return sample
    }

    data class Stride(val across: Float, val rise: Float)

    fun stride(player: AbstractClientPlayer, partial: Float): Stride {
        val speed = player.walkAnimation.speed(partial).coerceIn(0f, 1f)
        val phase = player.walkAnimation.position(partial) * (.6662f * .8f)
        val contact = if (player.onGround() && !player.isSwimming) speed else 0f
        return Stride(sin(phase) * contact, -cos(phase * 2f) * contact)
    }
}
