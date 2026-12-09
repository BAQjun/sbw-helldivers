package com.example.sbwhelldiver.item

import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.CustomData

open class C4Backpack(properties: Properties) : BackpackStratagemItem(properties) {
    override fun initializeClient(consumer: java.util.function.Consumer<net.neoforged.neoforge.client.extensions.common.IClientItemExtensions>) {
        consumer.accept(object : net.neoforged.neoforge.client.extensions.common.IClientItemExtensions {
            override fun getCustomRenderer() = com.example.sbwhelldiver.client.C4Visual.packItemRenderer
        })
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable("tooltip.sbw_helldiver.c4_backpack_charges", charges(stack), CAPACITY))
    }

    companion object {
        const val CAPACITY = 6
        private const val CHARGES = "C4Charges"

        fun charges(stack: ItemStack): Int {
            val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return CAPACITY
            return if (tag.contains(CHARGES)) tag.getInt(CHARGES).coerceIn(0, CAPACITY) else CAPACITY
        }

        internal fun setCharges(stack: ItemStack, count: Int) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.putInt(CHARGES, count) }
        }

    }
}
