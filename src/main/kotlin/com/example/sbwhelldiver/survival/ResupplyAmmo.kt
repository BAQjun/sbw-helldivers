package com.example.sbwhelldiver.survival

import com.atsuishio.superbwarfare.data.gun.Ammo
import com.atsuishio.superbwarfare.data.gun.AmmoConsumer
import com.atsuishio.superbwarfare.data.gun.GunProp
import com.atsuishio.superbwarfare.data.gun.toGunData
import com.example.sbwhelldiver.item.C4Backpack
import com.example.sbwhelldiver.item.C4Loadout
import com.example.sbwhelldiver.item.GuardDogBackpack
import com.example.sbwhelldiver.item.StratagemBackpacks
import com.example.sbwhelldiver.item.SupplyBackpack
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/** One grant per ammunition type, using the largest carried magazine of that type. */
object ResupplyAmmo {
    const val MAGAZINES_PER_GUN = 6
    // Some packs encode unlimited energy magazines as Int.MAX_VALUE.
    // Reject them before combining guns of the same calibre or filling boxes.
    private const val MAX_MAGAZINE = 4096
    private const val MAX_STACKS_PER_GRANT = 128

    fun grantSize(magazine: Int, loadAmount: Int = 1): Int? {
        if (magazine !in 1..MAX_MAGAZINE || loadAmount <= 0) return null
        return 1 + (magazine * MAGAZINES_PER_GUN - 1) / loadAmount
    }

    /** Both attached and loose cases use the verified native supply-box interaction event. */
    fun playPickupSound(level: net.minecraft.world.level.Level, x: Double, y: Double, z: Double) {
        if (!level.isClientSide) level.playSound(null, x, y, z,
            com.example.sbwhelldiver.init.ModSounds.EVENTS.getValue("sfx_supply_pickup").get(),
            net.minecraft.sounds.SoundSource.PLAYERS, 1f, 1f)
    }

    fun collectCase(player: ServerPlayer) {
        val backpack = StratagemBackpacks.equipped(player)
        if (backpack != null) {
            when (backpack.item) {
                is SupplyBackpack -> SupplyBackpack.restock(backpack)
                is GuardDogBackpack -> GuardDogBackpack.refill(backpack)
                is C4Backpack -> C4Loadout.restock(player, backpack)
            }
        }
        refill(player)
    }

    fun refill(player: ServerPlayer) {
        com.example.sbwhelldiver.item.StimContainer.refill(player)
        val stacks = (0 until player.inventory.containerSize).map { player.inventory.getItem(it) }
        val blacklist = com.example.sbwhelldiver.config.HelldiversConfig.resupplyWeaponBlacklist.get().toHashSet()
        val reserves = linkedMapOf<Ammo, Int>()
        val items = mutableListOf<Pair<ItemStack, Int>>()
        for (stack in stacks) {
            val gun = stack.toGunData() ?: continue
            if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.item).toString() in blacklist) continue
            val consumer = gun.selectedAmmoConsumer()
            com.example.sbwhelldiver.compat.SuperbWarfareApi.prepareAmmoConsumer(consumer)
            val magazine = gun.get(GunProp.MAGAZINE).coerceAtLeast(0)
            val loadAmount = consumer.loadAmount.coerceAtLeast(1)
            val amount = grantSize(magazine, loadAmount) ?: continue
            when (consumer.type) {
                AmmoConsumer.AmmoConsumeType.PLAYER_AMMO -> consumer.playerAmmoType?.let { reserves[it] = maxOf(reserves[it] ?: 0, amount) }
                AmmoConsumer.AmmoConsumeType.ITEM -> {
                    val ammo = consumer.stack()
                    if (ammo.isEmpty) continue
                    val index = items.indexOfFirst { ItemStack.isSameItemSameComponents(it.first, ammo) }
                    if (index < 0) items.add(ammo.copyWithCount(1) to amount)
                    else items[index] = items[index].first to maxOf(items[index].second, amount)
                }
                else -> Unit
            }
        }
        for ((ammo, amount) in reserves) {
            val before = ammo.get(player)
            val stored = minOf(amount, (ammo.limit - before).coerceAtLeast(0))
            if (stored > 0) ammo.add(player, stored)
            // Some capability providers report success without accepting ammunition.
            val accepted = (ammo.get(player) - before).coerceIn(0, stored)
            give(player, ammo.getItemStack(), amount - accepted)
        }
        for ((ammo, amount) in items) give(player, ammo, amount)
        if (net.neoforged.fml.ModList.get().isLoaded("tacz")) com.example.sbwhelldiver.compat.TaczResupply.refill(player, stacks, blacklist)
        player.inventory.setChanged()
        player.containerMenu.broadcastChanges()
    }

    fun give(player: ServerPlayer, template: ItemStack, amount: Int) {
        if (com.example.sbwhelldiver.config.HelldiversConfig.resupplyAmmoBoxOnly.get()) return
        if (template.isEmpty || amount !in 1..(MAX_MAGAZINE * MAGAZINES_PER_GUN)) return
        val size = template.maxStackSize
        if (size <= 0) return
        var left = amount
        repeat(MAX_STACKS_PER_GRANT) {
            if (left <= 0) return
            val count = minOf(left, size)
            val stack = template.copyWithCount(count)
            if (stack.isEmpty || stack.count != count) return
            left -= count
            player.inventory.add(stack)
            if (!stack.isEmpty) player.drop(stack, false)
        }
    }
}
