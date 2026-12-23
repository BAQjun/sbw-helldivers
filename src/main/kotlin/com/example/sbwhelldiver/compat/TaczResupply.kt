package com.example.sbwhelldiver.compat

import com.example.sbwhelldiver.survival.ResupplyAmmo
import com.tacz.guns.api.DefaultAssets
import com.tacz.guns.api.item.IAmmo
import com.tacz.guns.api.TimelessAPI
import com.tacz.guns.api.item.IGun
import com.tacz.guns.api.item.IAmmoBox
import com.tacz.guns.api.item.builder.AmmoItemBuilder
import com.tacz.guns.config.sync.SyncConfig
import com.tacz.guns.resource.pojo.data.gun.FeedType
import com.tacz.guns.util.AttachmentDataUtils
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/** Loaded only when TaCZ is present; no TaCZ types escape this adapter. */
object TaczResupply {
    fun refill(player: ServerPlayer, stacks: List<ItemStack>, blacklist: Set<String>) {
        val amounts = linkedMapOf<ResourceLocation, Int>()
        for (stack in stacks) {
            val gun = IGun.getIGunOrNull(stack) ?: continue
            val gunId = gun.getGunId(stack)
            if (gunId.toString() in blacklist || gun.useDummyAmmo(stack)) continue
            val data = TimelessAPI.getCommonGunIndex(gunId).orElse(null)?.gunData ?: continue
            // Even single-shot guns can use a real calibre as a placeholder for infinite reloads.
            val ammo = data.ammoId ?: continue
            if (ammo == DefaultAssets.EMPTY_AMMO_ID || data.reloadData?.isInfinite == true) continue
            val magazine = AttachmentDataUtils.getAmmoCountWithAttachment(stack, data)
            if (ResupplyAmmo.grantSize(magazine) == null) continue
            // Count inventory items for a complete reload, including scripted partial feeds.
            val itemsPerReload = when (data.script?.toString()) {
                "zeta:ac8_logic" -> (magazine + 4) / 5
                "zeta:gl21_logic", "zeta:m105_reload_logic" -> 5
                else -> if (data.reloadData?.type == FeedType.FUEL) 1 else magazine
            }
            val amount = itemsPerReload * ResupplyAmmo.MAGAZINES_PER_GUN
            amounts[ammo] = maxOf(amounts[ammo] ?: 0, amount)
        }
        for ((ammo, amount) in amounts) {
            val index = TimelessAPI.getCommonAmmoIndex(ammo).orElse(null) ?: continue
            if (index.stackSize <= 0) continue
            val template = AmmoItemBuilder.create().setId(ammo).build()
            if (template.isEmpty || template.maxStackSize <= 0 ||
                (template.item as? IAmmo)?.getAmmoId(template) != ammo) continue
            var remaining = amount
            // Fill matching boxes first, so empty universal boxes stay useful for other calibres.
            for (matching in listOf(true, false)) for (stack in stacks) {
                val box = stack.item as? IAmmoBox ?: continue
                if (remaining <= 0 || box.isCreative(stack) || box.isAllTypeCreative(stack)) continue
                val current = box.getAmmoCount(stack).coerceAtLeast(0)
                val same = box.getAmmoId(stack) == ammo
                if (same != matching || !same && current > 0) continue
                val capacity = (index.stackSize.toLong() * SyncConfig.AMMO_BOX_STACK_SIZE.get() * (box.getAmmoLevel(stack) + 1)).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
                val inserted = minOf(remaining, (capacity - current).coerceAtLeast(0))
                if (inserted > 0) {
                    box.setAmmoId(stack, ammo); box.setAmmoCount(stack, current + inserted); remaining -= inserted
                }
            }
            if (remaining > 0) ResupplyAmmo.give(player, template, remaining)
        }
    }
}
