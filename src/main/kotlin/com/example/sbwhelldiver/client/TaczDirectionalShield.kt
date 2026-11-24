package com.example.sbwhelldiver.client

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
import net.minecraft.client.player.LocalPlayer

internal object TaczDirectionalShield {
    fun aiming(player: LocalPlayer): Boolean = IClientPlayerGunOperator.fromLocalPlayer(player).isAim()
}
