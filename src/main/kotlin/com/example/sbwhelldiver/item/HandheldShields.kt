package com.example.sbwhelldiver.item

import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player

internal object HandheldShields {
    fun hand(player: Player): InteractionHand? {
        if (!player.isAlive || player.isSpectator) return null
        val main = player.mainHandItem.item
        if (main is DirectionalShieldItem || main is BallisticShieldItem) return InteractionHand.MAIN_HAND
        val off = player.offhandItem.item
        if (off is DirectionalShieldItem || off is BallisticShieldItem) return InteractionHand.OFF_HAND
        return null
    }
}
