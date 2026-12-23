package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.PatriotEntity
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import kotlin.math.abs

internal object PatriotServo {
    private val active = mutableMapOf<PatriotEntity, Loop>()
    private fun audible(mc: Minecraft, suit: PatriotEntity) =
        !suit.isRemoved && !suit.isWreck && suit.level() === mc.level &&
            suit.distanceToSqr(mc.gameRenderer.mainCamera.position) < 64.0 * 64.0

    fun prune(mc: Minecraft) {
        active.entries.removeIf { (suit, loop) ->
            val stale = !audible(mc,suit)
            if (stale) mc.soundManager.stop(loop)
            stale || loop.isStopped
        }
    }

    fun update(mc: Minecraft, suit: PatriotEntity) {
        if (!audible(mc,suit)) return
        val pitch = suit.pitchAt(1f)
        val loop = active.getOrPut(suit) { Loop(suit,pitch) }
        if (abs(loop.lastPitch-pitch) >= .35f && (suit.limb(0)>0 || suit.limb(1)>0)) {
            if (!loop.started) {
                mc.soundManager.play(loop)
                loop.started = true
            }
            loop.remaining = 3
        }
        loop.lastPitch = pitch
    }

    fun seatSound(suit: PatriotEntity, starting: Boolean) {
        val mc = Minecraft.getInstance()
        if (audible(mc, suit)) mc.soundManager.play(SeatSound(suit, starting))
    }

    private class SeatSound(val suit: PatriotEntity, starting: Boolean) :
        AbstractTickableSoundInstance(ModSounds.EVENTS.getValue(
            if (starting) "patriot_engine_start" else "patriot_engine_stop"
        ).get(), SoundSource.NEUTRAL, RandomSource.create()) {
        private val sequence = suit.seatSoundSequence
        init {
            // combat_walker_enter and combat_walker_player_exit containers: -9 dB.
            volume = .3548134f
            locate()
        }
        private fun locate() {
            x = suit.x
            y = suit.y + 2.9 + suit.seatMotion.sample(1, 1f)
            z = suit.z
        }
        override fun tick() {
            if (suit.isRemoved || suit.isWreck) return stop()
            if (sequence != suit.seatSoundSequence) {
                volume -= .12f
                if (volume <= 0f) return stop()
            }
            locate()
        }
    }

    private class Loop(val suit: PatriotEntity, var lastPitch: Float) :
        AbstractTickableSoundInstance(ModSounds.EVENTS.getValue("patriot_servo_loop").get(), SoundSource.NEUTRAL, RandomSource.create()) {
        var started = false
        var remaining = 0
        init {
            looping = true
            volume = .28f
            locate()
        }
        private fun locate() {
            x = suit.x
            y = suit.y + 3.28
            z = suit.z
        }
        override fun tick() {
            if (--remaining <= 0 || suit.isRemoved || suit.isWreck) stop() else locate()
        }
    }
}
