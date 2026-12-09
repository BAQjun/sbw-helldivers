package com.example.sbwhelldiver.item

import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.data.gun.ShootParameters
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.entity.FrvEntity
import net.minecraft.world.entity.Entity

/** The weapon stack belongs to the mount. Belt and reload state stay in the vehicle. */
class FrvMountedGunItem(properties: Properties) : GunItem(properties) {
    override fun hasMeleeAttack(data: GunData) = false
    override fun canEditAttachments(data: GunData) = false
    override fun canShoot(data: GunData, shooter: Entity?) = shooter is FrvEntity && shooter.canFireMountedGun()

    override fun shoot(parameters: ShootParameters) {
        val vehicle = parameters.ammoSupplier as? FrvEntity ?: return
        beforeShoot(parameters)
        if (vehicle.fireMountedGun(parameters)) afterShoot(parameters)
    }
}
