package com.example.sbwhelldiver.item

import com.example.sbwhelldiver.MOD_ID
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.component.CustomData
import net.minecraft.sounds.SoundEvents
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.AbstractArrow
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.bus.api.EventPriority
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent

@EventBusSubscriber(modid = MOD_ID)
object BallisticShield {
    const val CAPACITY = 160f
    private const val DAMAGE = "BallisticShieldRemaining"

    private fun heldHand(player: Player): InteractionHand? =
        HandheldShields.hand(player)?.takeIf { player.getItemInHand(it).item is BallisticShieldItem }

    fun hand(player: Player): InteractionHand? = heldHand(player)?.takeUnless { player.isPassenger }

    fun onBack(player: Player): ItemStack? {
        if (!player.isAlive || player.isSpectator) return null
        val hand = heldHand(player)
        if (hand != null) {
            val gun = player.mainHandItem
            return player.offhandItem.takeIf {
                hand == InteractionHand.OFF_HAND && DirectionalShield.isGun(gun) && !DirectionalShield.isSupportedGun(gun)
            }
        }
        return StratagemBackpacks.equipped(player)?.takeIf { it.item is BallisticShieldItem }
    }

    fun equipped(player: Player): ItemStack? = hand(player)?.let(player::getItemInHand) ?: onBack(player)

    fun canUseByHand(player: Player, hand: InteractionHand): Boolean =
        hand(player) == hand && !DirectionalShield.holdingGun(player)

    fun usingByHand(player: Player): Boolean =
        player.isUsingItem && player.useItem.item is BallisticShieldItem && canUseByHand(player, player.usedItemHand)

    fun withGun(player: Player): Boolean =
        hand(player) == InteractionHand.OFF_HAND && DirectionalShield.isGun(player.mainHandItem)

    fun canAim(player: Player): Boolean = withGun(player) && DirectionalShield.isSupportedGun(player.mainHandItem)

    fun raised(player: Player): Boolean =
        usingByHand(player) || (canAim(player) && DirectionalShield.gunAiming(player))

    fun remaining(stack: ItemStack): Float {
        val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()
        return if (tag != null && tag.contains(DAMAGE, 99))
            tag.getFloat(DAMAGE).takeIf(Float::isFinite)?.coerceIn(0f, CAPACITY) ?: CAPACITY
        else CAPACITY
    }

    @JvmStatic
    fun blocks(player: Player, source: DamageSource): Boolean {
        if (!raised(player) || source.`is`(DamageTypeTags.BYPASSES_SHIELD) ||
            source.`is`(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false
        if ((source.directEntity as? AbstractArrow)?.pierceLevel?.toInt()?.let { it > 0 } == true) return false
        val origin = source.sourcePosition ?: return false
        val towardSource = origin.subtract(player.position())
        val facing = player.getViewVector(1f)
        return towardSource.x * facing.x + towardSource.z * facing.z > 0.0
    }

    data class Face(val origin: Vec3, val normal: Vec3, val right: Vec3,
                    val halfWidth: Double = .42, val halfHeight: Double = .83) {
        private val up = normal.cross(right)

        fun intersection(from: Vec3, to: Vec3): Double? {
            val distance = from.subtract(origin).dot(normal)
            val approach = from.subtract(to).dot(normal)
            if (distance < 0 || approach <= 1e-8) return null
            val t = distance / approach
            return t.takeIf { it <= 1.0 && contains(from.lerp(to, it)) }
        }

        fun contains(point: Vec3): Boolean {
            val offset = point.subtract(origin)
            return abs(offset.dot(normal)) < 1e-4 &&
                abs(offset.dot(right)) <= halfWidth && abs(offset.dot(up)) <= halfHeight
        }
    }

    fun face(player: Player): Face {
        val look = player.getViewVector(1f)
        val right = Vec3.directionFromRotation(0f, player.yRot - 90f)
        val center = player.eyePosition.add(look.scale(.48)).subtract(look.cross(right).scale(.48))
        return Face(center, look, right)
    }

    fun rearFace(player: Player): Face {
        val yaw = player.yBodyRot
        val normal = Vec3.directionFromRotation(0f, yaw).scale(-1.0)
        val right = Vec3.directionFromRotation(0f, yaw + 90f)
        val offset = if (usesOuterMount(player)) .49 else .32
        val center = player.position().add(0.0, player.bbHeight * .68, 0.0).add(normal.scale(offset))
        return Face(center, normal, right, .297, .493)
    }

    fun usesOuterMount(player: Player): Boolean =
        StratagemBackpacks.equipped(player)?.let { it.item !is BallisticShieldItem } == true

    fun projectileFace(player: Player, firearm: Boolean, projectile: Projectile): Face? {
        if (firearm && raised(player)) return face(player)
        if (projectile is AbstractArrow && projectile.pierceLevel > 0) return null
        return if (onBack(player) != null) rearFace(player) else null
    }

    fun absorb(player: Player, damage: Float, rear: Boolean = false): Boolean {
        if (!damage.isFinite() || damage < 0f || (!rear && damage == 0f)) return false
        val hand = hand(player)
        val stack = if (rear) onBack(player) else hand?.let(player::getItemInHand)
        if (stack == null) return false
        if (damage == 0f) return true
        if (player.level().isClientSide || player.abilities.invulnerable) return true
        val remaining = remaining(stack) - damage
        if (remaining > 0f) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.putFloat(DAMAGE, remaining) }
        } else {
            if (hand != null) player.level().broadcastEntityEvent(player, (if (hand == InteractionHand.MAIN_HAND) 47 else 48).toByte())
            if (hand == null) StratagemBackpacks.remove(player, stack)
            else {
                stack.shrink(1)
                if (player.isUsingItem && player.usedItemHand == hand) player.stopUsingItem()
            }
            player.playSound(SoundEvents.SHIELD_BREAK, .8f, 1f)
        }
        return true
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onBlock(event: LivingShieldBlockEvent) {
        val player = event.entity as? Player ?: return
        if (!blocks(player, event.damageSource) || !absorb(player, event.blockedDamage)) return
        event.setBlocked(true)
        event.setShieldDamage(0f)
    }
}
