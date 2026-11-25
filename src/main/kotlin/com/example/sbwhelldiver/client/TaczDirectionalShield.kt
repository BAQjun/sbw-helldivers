package com.example.sbwhelldiver.client

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
import com.tacz.guns.api.entity.IGunOperator
import com.tacz.guns.client.gameplay.LocalPlayerDataHolder
import net.minecraft.client.player.LocalPlayer
import java.util.WeakHashMap
import java.util.function.Predicate

internal object TaczDirectionalShield {
    private val pendingReloads = WeakHashMap<LocalPlayerDataHolder, Predicate<IGunOperator>>()

    @JvmStatic
    fun startReloadAnimation(data: LocalPlayerDataHolder) {
        data.lockedCondition?.let { pendingReloads[data] = it }
    }

    fun reloading(player: LocalPlayer): Boolean =
        IGunOperator.fromLivingEntity(player).synReloadState.stateType.isReloading

    fun animatingReload(player: LocalPlayer): Boolean {
        if (reloading(player)) return true
        // Use TaCZ's own pending reload lock while waiting for the synced state.
        val data = IClientPlayerGunOperator.fromLocalPlayer(player).dataHolder
        val pendingReload = pendingReloads[data] ?: return false
        if (data.lockedCondition === pendingReload) return true
        pendingReloads.remove(data)
        return false
    }

    fun aiming(player: LocalPlayer): Boolean = IClientPlayerGunOperator.fromLocalPlayer(player).isAim()
}
