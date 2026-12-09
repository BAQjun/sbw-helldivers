package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.sounds.SoundSource
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

internal object SoloSiloAudio {
    fun play(level: Level, at: Vec3, cue: String, source: SoundSource = SoundSource.BLOCKS) {
        val sound = ModSounds.EVENTS.getValue("sfx_solo_silo_$cue").get()
        level.playSound(null, at.x, at.y, at.z, sound, source, 1f, 1f)
    }

    fun impact(level: Level, at: Vec3) {
        // The original Wwise event plays these three banks of variants together.
        // Their original 200 ms and 250 ms delays are encoded in the assets.
        play(level, at, "impact_crack")
        play(level, at, "impact_body")
        play(level, at, "impact_tail")
    }
}
