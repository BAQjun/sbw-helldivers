package com.example.sbwhelldiver.item

import com.example.sbwhelldiver.client.BallisticShieldVisual
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.UseAnim
import net.minecraft.util.Mth
import kotlin.math.roundToInt
import net.minecraft.world.level.Level
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions
import java.util.function.Consumer

class BallisticShieldItem(properties: Properties) : BackpackStratagemItem(properties) {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun initializeClient(consumer: Consumer<IClientItemExtensions>) {
        consumer.accept(object : IClientItemExtensions {
            override fun getCustomRenderer() = BallisticShieldVisual.itemRenderer
        })
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (!BallisticShield.canUseByHand(player, hand)) return InteractionResultHolder.pass(stack)
        if (player.isShiftKeyDown && player.getItemBySlot(EquipmentSlot.CHEST).isEmpty &&
            StratagemBackpacks.equipped(player) == null) return super.use(level, player, hand)
        player.startUsingItem(hand)
        return InteractionResultHolder.consume(stack)
    }

    override fun getUseDuration(stack: ItemStack, entity: LivingEntity) = 72000

    override fun getUseAnimation(stack: ItemStack) = UseAnim.BLOCK

    override fun isBarVisible(stack: ItemStack) = BallisticShield.remaining(stack) < BallisticShield.CAPACITY

    override fun getBarWidth(stack: ItemStack) =
        (13 * BallisticShield.remaining(stack) / BallisticShield.CAPACITY).roundToInt()

    override fun getBarColor(stack: ItemStack) =
        Mth.hsvToRgb(BallisticShield.remaining(stack) / BallisticShield.CAPACITY / 3f, 1f, 1f)

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable("tooltip.sbw_helldiver.ballistic_shield",
            kotlin.math.ceil(BallisticShield.remaining(stack)).toInt(), BallisticShield.CAPACITY.toInt()).withStyle(ChatFormatting.GRAY))
        tooltip.add(Component.translatable("tooltip.sbw_helldiver.ballistic_shield.back").withStyle(ChatFormatting.GRAY))
    }
}
