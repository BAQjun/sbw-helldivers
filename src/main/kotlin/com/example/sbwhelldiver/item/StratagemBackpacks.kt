package com.example.sbwhelldiver.item

import com.example.sbwhelldiver.entity.FrvEntity


import com.example.sbwhelldiver.MOD_ID

import net.minecraft.core.registries.Registries

import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer

import net.minecraft.tags.TagKey

import net.minecraft.world.entity.EquipmentSlot

import net.minecraft.world.entity.player.Player

import net.minecraft.world.item.Item

import net.minecraft.world.item.ItemStack

import net.minecraftforge.fml.ModList



/** A player can equip one backpack stratagem across the chest and back slots. */

object StratagemBackpacks {

    val tag = TagKey.create(Registries.ITEM, ResourceLocation(MOD_ID, "backpack_stratagems"))

    val usesCurios get() = ModList.get().isLoaded("curios")



    internal fun createGuardDog(properties: Item.Properties, laser: Boolean = false, stun: Boolean = false, flame: Boolean = false, gas: Boolean = false): GuardDogBackpack =

        if (usesCurios) BackpackCurios.createGuardDog(properties, laser, stun, flame, gas) else GuardDogBackpack(properties, laser, stun, flame, gas)



    internal fun createHellbomb(properties: Item.Properties): HellbombBackpack =
        if (usesCurios) BackpackCurios.createHellbomb(properties) else HellbombBackpack(properties)

    internal fun equipArmedHellbomb(player: ServerPlayer, stack: ItemStack): Boolean {
        if (equipped(player) != null) return false
        if (usesCurios) return BackpackCurios.equipArmedHellbomb(player, stack)
        if (!player.getItemBySlot(EquipmentSlot.CHEST).isEmpty) return false
        player.setItemSlot(EquipmentSlot.CHEST, stack)
        return true
    }

    internal fun createC4(properties: Item.Properties): C4Backpack =
        if (usesCurios) BackpackCurios.createC4(properties) else C4Backpack(properties)

    internal fun createSupply(properties: Item.Properties): SupplyBackpack =
        if (usesCurios) BackpackCurios.createSupply(properties) else SupplyBackpack(properties)

    internal fun createJumpPack(properties: Item.Properties): JumpPack =
        if (usesCurios) BackpackCurios.createJumpPack(properties) else JumpPack(properties)

    internal fun createHoverPack(properties: Item.Properties): HoverPack =
        if (usesCurios) BackpackCurios.createHoverPack(properties) else HoverPack(properties)
    internal fun createWarpPack(properties: Item.Properties): WarpPack =
        if (usesCurios) BackpackCurios.createWarpPack(properties) else WarpPack(properties)

    fun remove(player: Player, stack: ItemStack) {
        if (chest(player) === stack) player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY)
        else if (usesCurios) BackpackCurios.remove(player, stack)
    }

    internal fun createShieldPack(properties: Item.Properties): ShieldPack =
        if (usesCurios) BackpackCurios.createShieldPack(properties) else ShieldPack(properties)

    fun handlesBackpackKey(stack: ItemStack?): Boolean = when (stack?.item) {
        is HellbombBackpack, is GuardDogBackpack, is SupplyBackpack, is C4Backpack, is JumpPack, is HoverPack, is WarpPack -> true
        else -> false
    }

    fun interact(player: ServerPlayer, forward: Int = 0, left: Int = 0) {
        if (FrvEntity.isDriving(player)) return
        if (!player.isAlive || player.isSpectator || forward !in -1..1 || left !in -1..1) return
        val stack = equipped(player) ?: return
        when (stack.item) {
            is HellbombBackpack -> HellbombBackpack.interact(player, stack)
            is C4Backpack -> C4Loadout.toggle(player, stack)
            is SupplyBackpack -> SupplyBackpack.useCase(player, stack)
            is GuardDogBackpack -> GuardDogBackpack.toggle(player)
            is JumpPack -> JumpPackFlight.start(player, stack, forward, left)
            is HoverPack -> HoverPackFlight.start(player, stack, forward, left)
            is WarpPack -> WarpPackFlight.start(player, stack)
        }
    }

    internal fun chest(player: Player): ItemStack? =

        player.getItemBySlot(EquipmentSlot.CHEST).takeIf { it.`is`(tag) }



    internal fun back(player: Player): ItemStack? =

        if (usesCurios) BackpackCurios.equipped(player) else null



    fun equipped(player: Player): ItemStack? = back(player) ?: chest(player)

}
