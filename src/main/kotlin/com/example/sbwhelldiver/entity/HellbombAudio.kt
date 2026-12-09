package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.item.HellbombBackpack
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

internal object HellbombAudio {
    const val PACK_ALARM_START_TICK = 40L
    private data class Blast(val level: ServerLevel, val position: Vec3, val replaceSound: Boolean, val replaceParticles: Boolean)
    private val nativeBlast = ThreadLocal<Blast>()

    @JvmStatic
    fun replacesExplosionSound(level: ServerLevel, position: Vec3): Boolean =
        nativeBlast.get()?.let { it.replaceSound && it.level === level && it.position == position } == true

    @JvmStatic
    fun replacesExplosionParticles(level: ServerLevel, position: Vec3): Boolean =
        nativeBlast.get()?.let { it.replaceParticles && it.level === level && it.position == position } == true

    fun elapsedSeconds(fuseEnd: Long, now: Long, partial: Float): Float {
        if (fuseEnd <= 0) return 0f
        val ticks = HellbombBackpack.FUSE_TICKS - (fuseEnd - now)
        return ((ticks + partial) / 20f).coerceIn(0f, HellbombBackpack.FUSE_TICKS / 20f)
    }

    private fun play(level: ServerLevel, at: Vec3, source: SoundSource, id: String) {
        val sound = ModSounds.EVENTS.getValue("sfx_hellbomb_$id").get()
        level.playSound(null, at.x, at.y, at.z, sound, source, 1f, 1f)
    }

    fun fixedTick(level: ServerLevel, bomb: HellbombEntity, fuseStart: Long, fuseEnd: Long) {
        val tick = level.gameTime - fuseStart
        fun play(id: String) {
            val sound = ModSounds.EVENTS.getValue("sfx_hellbomb_$id").get()
            level.playSound(null, bomb, sound, SoundSource.BLOCKS, 1f, 1f)
        }
        when (tick) {
            4L, 46L, 91L -> play("mechanism")
            6L -> play("open")
            16L -> play("release")
            50L -> {
                play("motor")
                play("motor_drive")
            }
            HellbombEntity.ARMING_TICKS.toLong() -> play("armed")
            120L -> play("warning")
        }
        // The fixed device's last cue starts 1.4 seconds before the world explosion.
        if (fuseEnd - level.gameTime == 28L) play("final")
    }

    fun packStart(level: ServerLevel, at: Vec3) {
        play(level, at, SoundSource.PLAYERS, "pack_open")
        play(level, at, SoundSource.PLAYERS, "pack_actuator")
    }

    fun packTick(level: ServerLevel, packCarrier: Entity, fuseEnd: Long) {
        val remaining = fuseEnd - level.gameTime
        val tick = HellbombBackpack.FUSE_TICKS - remaining
        fun play(id: String) = play(level, packCarrier.position(), SoundSource.PLAYERS, id)
        when {
            remaining == 7L -> play("pack_blast_start")
            tick == 20L -> play("armed")
            tick == 180L -> play("pack_final")
            tick == 184L -> play("pack_final_mechanism")
            tick in PACK_ALARM_START_TICK..160L && tick % 20L == 0L -> play("pack_warning")
        }
    }

    fun withCustomBlast(level: ServerLevel, at: Vec3, replaceSound: Boolean = true,
                        replaceParticles: Boolean = true, explode: () -> Unit) {
        val previous = nativeBlast.get()
        nativeBlast.set(Blast(level, at, replaceSound, replaceParticles))
        try {
            explode()
        } finally {
            if (previous == null) nativeBlast.remove() else nativeBlast.set(previous)
        }
    }
}
