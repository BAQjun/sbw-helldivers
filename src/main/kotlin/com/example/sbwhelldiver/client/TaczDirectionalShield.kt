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

    fun reloadArmPhase(player: LocalPlayer): DirectionalShieldArmBlend.ReloadPhase {
        val state = IGunOperator.fromLivingEntity(player).synReloadState.stateType
        val data = IClientPlayerGunOperator.fromLocalPlayer(player).dataHolder
        if (state.isReloading) {
            pendingReloads.remove(data)
            return if (state.isReloadFinishing) DirectionalShieldArmBlend.ReloadPhase.RETURN
            else DirectionalShieldArmBlend.ReloadPhase.HANDLING
        }
        // Use TaCZ's pending reload lock while waiting for the first synced phase.
        val pending = pendingReloads[data]
        if (pending != null && data.lockedCondition === pending) return DirectionalShieldArmBlend.ReloadPhase.HANDLING
        pendingReloads.remove(data)
        return DirectionalShieldArmBlend.ReloadPhase.IDLE
    }

    fun aiming(player: LocalPlayer): Boolean = IClientPlayerGunOperator.fromLocalPlayer(player).isAim()
}
