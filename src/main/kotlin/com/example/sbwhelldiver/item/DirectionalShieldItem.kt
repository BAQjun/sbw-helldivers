package com.example.sbwhelldiver.item

import com.example.sbwhelldiver.client.DirectionalShieldVisual
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions
import java.util.function.Consumer

class DirectionalShieldItem(properties: Properties) : Item(properties) {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun initializeClient(consumer: Consumer<IClientItemExtensions>) {
        consumer.accept(object : IClientItemExtensions {
            override fun getCustomRenderer() = DirectionalShieldVisual.itemRenderer
        })
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable("tooltip.sbw_helldiver.directional_shield").withStyle(ChatFormatting.GRAY))
    }
}
