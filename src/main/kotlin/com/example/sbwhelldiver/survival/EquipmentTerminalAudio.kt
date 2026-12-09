package com.example.sbwhelldiver.survival

import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource

internal object EquipmentTerminalAudio {
    fun input(player: ServerPlayer) = play(player, "terminal_input")
    fun error(player: ServerPlayer) = play(player, "terminal_error")

    private fun play(player: ServerPlayer, id: String) {
        val sound = ModSounds.EVENTS.getValue(id).get()
        player.playNotifySound(sound, SoundSource.PLAYERS, 1f, 1f)
    }
}
