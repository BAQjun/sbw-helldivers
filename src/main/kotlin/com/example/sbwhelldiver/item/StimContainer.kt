package com.example.sbwhelldiver.item

import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.CustomData

import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.effect.MobEffectCategory
import com.example.sbwhelldiver.network.StimAnimation
import java.util.WeakHashMap

class StimContainer(properties: Properties) : Item(properties) {
    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable("tooltip.sbw_helldiver.stim", count(stack), CAPACITY))
    }

    companion object {
        const val CAPACITY = 4
        private const val KEY = "StimCharges"
        private const val DURATION = 80
        private data class Course(var delay: Int, var remaining: Int = DURATION)
        private val courses = WeakHashMap<ServerPlayer, Course>()

        fun register() {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(::tick)
        }

        fun count(stack: ItemStack) = (stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getInt(KEY) ?: 0).coerceIn(0, CAPACITY)

        private fun set(stack: ItemStack, amount: Int) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.putInt(KEY, amount) }
        }

        // One shared grant across the equipped container and all nine hotbar slots.
        private inline fun containers(player: Player, visit: (ItemStack) -> Unit) {
            UtilitySlot.STIM.equipped(player)?.let(visit)
            for (slot in 0..8) {
                val stack = player.inventory.getItem(slot)
                if (stack.item is StimContainer) visit(stack)
            }
        }

        fun available(player: Player): Int? {
            var total: Int? = null
            containers(player) { total = (total ?: 0) + count(it) }
            return total
        }

        fun refill(player: ServerPlayer) {
            var left = 2
            containers(player) {
                val current = count(it)
                val added = minOf(left, CAPACITY - current)
                if (added > 0) set(it, current + added)
                left -= added
                if (left == 0) return
            }
        }

        fun inject(player: ServerPlayer, duration: Int, contact: Int) {
            if (!player.isAlive || player.isSpectator || player.cooldowns.isOnCooldown(com.example.sbwhelldiver.init.ModItems.STIM_CONTAINER.get())) return
            val ticks = duration.coerceIn(10, 30)
            containers(player) { stack ->
                val current = count(stack)
                if (current == 0) return@containers
                player.stopUsingItem()
                set(stack, current - 1)
                player.cooldowns.addCooldown(stack.item, ticks)
                courses[player] = Course(contact.coerceIn(1, ticks - 1))
                StimAnimation(ticks).send(player)
                return
            }
        }

        private fun tick(event: net.neoforged.neoforge.event.tick.PlayerTickEvent.Pre) {
            val player = event.entity as? ServerPlayer ?: return
            val course = courses[player] ?: return
            if (!player.isAlive || player.isSpectator) {
                courses.remove(player)
                return
            }
            if (course.delay > 0 && --course.delay > 0) return
            if (course.remaining == DURATION) {
                player.level().playSound(null, player.x, player.y, player.z,
                    com.example.sbwhelldiver.init.ModSounds.EVENTS.getValue("sfx_stim_inject").get(),
                    net.minecraft.sounds.SoundSource.PLAYERS, .8f, 1f)
            }
            if (course.remaining % 5 == 0) player.heal(20f)
            player.activeEffects.filter { it.effect.value().category == MobEffectCategory.HARMFUL }
                .forEach { player.removeEffect(it.effect) }
            player.foodData.foodLevel = 20
            player.foodData.setSaturation(20f)
            if (--course.remaining == 0) courses.remove(player)
        }
    }
}
