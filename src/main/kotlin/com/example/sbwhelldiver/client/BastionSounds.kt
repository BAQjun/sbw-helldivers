package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.BastionEntity
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import kotlin.math.abs

internal object BastionSounds {
    private val cues = arrayOf("bastion_engine", "bastion_drive", "bastion_mechanical", "storm_spin")
    private val active = mutableMapOf<BastionEntity, Array<Loop?>>()

    private fun audible(mc: Minecraft, tank: BastionEntity) =
        !tank.isRemoved && !tank.isWreck && tank.level() === mc.level &&
            tank.distanceToSqr(mc.gameRenderer.mainCamera.position) <= 72.0 * 72.0

    fun prune(mc: Minecraft) {
        active.entries.removeIf { (tank, layers) ->
            val stale = !audible(mc,tank)
            if (stale) layers.forEach { it?.let(mc.soundManager::stop) }
            stale || layers.all { it == null || it.isStopped }
        }
    }

    fun update(mc: Minecraft, tank: BastionEntity, checkChannels: Boolean) {
        if (!audible(mc,tank)) return
        val running = tank.liters > 0f && tank.getNthEntity(0) != null
        if (!running && tank.rotationSpeed == 0f && tank !in active) return
        val layers = active.getOrPut(tank) { arrayOfNulls(cues.size) }
        val speed = maxOf(abs(tank.wheelAngle[0]-tank.lastWheelAngle[0]),
            abs(tank.wheelAngle[1]-tank.lastWheelAngle[1])) * (72f / 114.59f)
        val load = ((tank.rpm - 650f) / 4350f).coerceIn(0f,1f)
        val motion = (speed / 33f).coerceIn(0f,1f)
        val manager = mc.soundManager
        for (i in cues.indices) {
            val target = if (i == 3) tank.rotationSpeed * .24f else if (!running) 0f else when (i) {
                0 -> .32f - motion * .12f
                1 -> motion * .34f
                else -> motion * .26f
            }
            var layer = layers[i]
            if (layer == null || layer.isStopped || checkChannels && !manager.isActive(layer)) {
                layer?.let(manager::stop)
                layers[i] = null
                if (target < .008f) continue
                layer = Loop(tank,cues[i])
                layers[i] = layer
                manager.play(layer)
            }
            layer.gain = target
            layer.rate = if (i == 3) .58f + tank.rotationSpeed * .42f else if (i == 0) .89f + load * .23f else .80f + motion * .32f
        }
    }

    private class Loop(private val tank: BastionEntity, cue: String) :
        AbstractTickableSoundInstance(ModSounds.EVENTS.getValue(cue).get(), SoundSource.NEUTRAL, RandomSource.create()) {
        var gain = .01f
        var rate = 1f
        init {
            volume = gain
            looping = true
            delay = 0
            tick()
        }
        override fun tick() {
            x = tank.x
            y = tank.y + 1.0
            z = tank.z
            volume = Mth.lerp(.2f,volume,gain)
            pitch = Mth.lerp(.2f,pitch,rate)
            if (tank.isRemoved || tank.isWreck || volume < .007f && gain < .008f) stop()
        }
    }
}
