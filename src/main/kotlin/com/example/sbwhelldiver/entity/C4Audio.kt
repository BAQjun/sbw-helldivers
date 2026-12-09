package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.Vec3

internal object C4Audio {
    enum class Cue(val id: String) {
        DRAW("draw"), STOW("stow"), RELOAD("reload"), THROW("throw"), ATTACH("attach"),
        TRIGGER("trigger"), BLAST("blast")
    }

    fun play(level: ServerLevel, at: Vec3, cue: Cue) {
        val sound = ModSounds.EVENTS.getValue("sfx_c4_${cue.id}").get()
        val source = if (cue == Cue.BLAST) SoundSource.BLOCKS else SoundSource.PLAYERS
        level.playSound(null, at.x, at.y, at.z, sound, source, 1f, 1f)
    }
}
