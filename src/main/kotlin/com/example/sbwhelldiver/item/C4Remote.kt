package com.example.sbwhelldiver.item

import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.item.gun.GunItem
import net.minecraft.world.entity.Entity
import java.util.function.Consumer
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions

/** Only the C4 loadout selects this stack; its shots are transactions against the equipped pack. */
class C4Remote(properties: Properties) : GunItem(properties) {
    override fun getCustomMagazine(data: GunData) = 1
    override fun hasMeleeAttack(data: GunData) = false
    override fun canEditAttachments(data: GunData) = false
    override fun canShoot(data: GunData, shooter: Entity?) = false

    override fun initializeClient(consumer: Consumer<IClientItemExtensions>) {
        consumer.accept(object : IClientItemExtensions {
            override fun getCustomRenderer() = com.example.sbwhelldiver.client.C4Visual.remoteItemRenderer
        })
    }

    companion object {
        fun setAmmo(data: GunData, chamber: Int, reserve: Int) {
            data.ammo.set(chamber)
            // SBW draws virtual ammunition separately and subtracts it from its reserve display.
            data.virtualAmmo.set(0)
            data.backupAmmoCount.set(reserve)
            // SBW can rebuild the cached GunData for this virtual stack.
            com.example.sbwhelldiver.compat.SuperbWarfareApi.invalidateGunState(data)
            data.save()
        }
    }
}
