package com.example.sbwhelldiver.client

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
import com.tacz.guns.api.entity.IGunOperator
import net.minecraft.client.player.LocalPlayer

internal object TaczDirectionalShield {
    fun reloading(player: LocalPlayer): Boolean =
        IGunOperator.fromLivingEntity(player).synReloadState.stateType.isReloading

    fun aiming(player: LocalPlayer): Boolean = IClientPlayerGunOperator.fromLocalPlayer(player).isAim()
}
