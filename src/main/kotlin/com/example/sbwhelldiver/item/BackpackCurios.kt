package com.example.sbwhelldiver.item



import net.minecraft.server.level.ServerPlayer

import net.minecraft.world.entity.EquipmentSlot

import net.minecraft.world.entity.player.Player

import net.minecraft.world.item.Item

import net.minecraft.world.item.ItemStack

import net.minecraftforge.common.MinecraftForge

import net.minecraftforge.eventbus.api.Event.Result

import net.minecraftforge.event.TickEvent

import top.theillusivec4.curios.api.CuriosApi

import top.theillusivec4.curios.api.SlotContext

import top.theillusivec4.curios.api.event.CurioEquipEvent

import top.theillusivec4.curios.api.type.capability.ICurioItem



internal object BackpackCurios {

    private const val BACK = "back"



    fun register() {

        MinecraftForge.EVENT_BUS.addListener(::restrictBackpack)

        MinecraftForge.EVENT_BUS.addListener(::returnForcedDuplicates)

    }



    fun createGuardDog(properties: Item.Properties, laser: Boolean, stun: Boolean, flame: Boolean, gas: Boolean): GuardDogBackpack = CurioGuardDogBackpack(properties, laser, stun, flame, gas)



    fun createHellbomb(properties: Item.Properties): HellbombBackpack = CurioHellbombBackpack(properties)

    fun equipArmedHellbomb(player: ServerPlayer, stack: ItemStack): Boolean {
        val back = slots(player) ?: return false
        val index = (0 until back.slots).firstOrNull { back.getStackInSlot(it).isEmpty } ?: return false
        back.setStackInSlot(index, stack)
        return true
    }

    fun createC4(properties: Item.Properties): C4Backpack = CurioC4Backpack(properties)

    fun createSupply(properties: Item.Properties): SupplyBackpack = CurioSupplyBackpack(properties)

    fun createJumpPack(properties: Item.Properties): JumpPack = CurioJumpPack(properties)

    fun createHoverPack(properties: Item.Properties): HoverPack = CurioHoverPack(properties)
    fun createWarpPack(properties: Item.Properties): WarpPack = CurioWarpPack(properties)
    fun createShieldPack(properties: Item.Properties): ShieldPack = CurioShieldPack(properties)


    private fun slots(player: Player) =

        CuriosApi.getCuriosInventory(player).orElse(null)?.getStacksHandler(BACK)?.orElse(null)?.stacks



    fun remove(player: Player, stack: ItemStack) {
        val slots = slots(player) ?: return
        for (index in 0 until slots.slots) {
            if (slots.getStackInSlot(index) !== stack) continue
            slots.setStackInSlot(index, ItemStack.EMPTY)
            return
        }
    }

    fun equipped(player: Player): ItemStack? {

        val slots = slots(player) ?: return null

        for (index in 0 until slots.slots) {

            val stack = slots.getStackInSlot(index)

            if (stack.`is`(StratagemBackpacks.tag)) return stack

        }

        return null

    }



    private fun restrictBackpack(event: CurioEquipEvent) {

        if (!event.stack.`is`(StratagemBackpacks.tag)) return

        val slot = event.slotContext

        val player = slot.entity() as? Player

        if (slot.identifier() != BACK || slot.cosmetic() || player == null) {

            event.result = Result.DENY

            return

        }
        // Curios may validate restored stacks before publishing the rebuilt back slot.
        val back = slots(player) ?: return
        if (slot.index() in 0 until back.slots && back.getStackInSlot(slot.index()) === event.stack) return
        if (StratagemBackpacks.chest(player) != null) {
            event.result = Result.DENY
            return
        }

        for (index in 0 until back.slots) {

            if (index != slot.index() && back.getStackInSlot(index).`is`(StratagemBackpacks.tag)) {

                event.result = Result.DENY

                return

            }

        }

    }



    private fun returnForcedDuplicates(event: TickEvent.PlayerTickEvent) {
        if(event.phase != TickEvent.Phase.END) return

        val player = event.player as? ServerPlayer ?: return

        if (!player.isAlive || player.isSpectator || player.tickCount % 10 != 0) return

        val slots = slots(player) ?: return

        var equipped: ItemStack? = null

        for (index in 0 until slots.slots) {

            val stack = slots.getStackInSlot(index)

            if (!stack.`is`(StratagemBackpacks.tag)) continue

            if (equipped == null) {
                equipped = stack
                continue
            }
            slots.setStackInSlot(index, ItemStack.EMPTY)
            if (stack !== equipped) player.inventory.placeItemBackInInventory(stack)

        }

        val chest = StratagemBackpacks.chest(player)

        if (equipped != null && chest != null) {

            player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY)

            if (chest !== equipped) player.inventory.placeItemBackInInventory(chest)

        }

    }

}



private class CurioJumpPack(properties: Item.Properties) : JumpPack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
}

private class CurioHoverPack(properties: Item.Properties) : HoverPack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
}
private class CurioWarpPack(properties: Item.Properties) : WarpPack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
}

private class CurioShieldPack(properties: Item.Properties) : ShieldPack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
}

private class CurioC4Backpack(properties: Item.Properties) : C4Backpack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
}

private class CurioSupplyBackpack(properties: Item.Properties) : SupplyBackpack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
}

private class CurioGuardDogBackpack(properties: Item.Properties, laser: Boolean, stun: Boolean, flame: Boolean, gas: Boolean) : GuardDogBackpack(properties, laser, stun, flame, gas), ICurioItem {

    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true



    override fun curioTick(slotContext: SlotContext, stack: ItemStack) {

        val player = slotContext.entity() as? ServerPlayer ?: return

        service(stack, player.serverLevel(), player)

    }

}

private class CurioHellbombBackpack(properties: Item.Properties) : HellbombBackpack(properties), ICurioItem {
    override fun canEquipFromUse(slotContext: SlotContext, stack: ItemStack) = true
    override fun canUnequip(slotContext: SlotContext, stack: ItemStack) = !HellbombBackpack.armed(stack)
}
