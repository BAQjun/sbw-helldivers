package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.FrvEntity
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.phys.Vec3
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.event.TickEvent
import kotlin.math.abs

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object FrvEngineSounds {
    private val engines = HashMap<FrvEntity, EngineMix>()
    private val roadCues = arrayOf("frv_road_low", "frv_road_mid", "frv_road_high", "frv_road_peak")
    private val roadBlends = arrayOf(0f..25f, 41.243f..59.003f, 70.068f..93.930f)
    // Pulse frequencies from the ADM3 sample headers for media 423472179 in vehicle_frv.bnk.
    private val acceleration = DriveRamp("load", floatArrayOf(
        15.36f, 18.09f, 22.13f, 26.80f, 31.50f, 36.34f, 42.07f, 46.65f, 51.45f
    ))
    private val coasting = DriveRamp("coast", floatArrayOf(
        14.84f, 17.73f, 20.31f, 24.73f, 28.67f, 34.19f, 39.54f, 45.03f, 51.84f
    ))
    private val cues = arrayOf("frv_engine") + roadCues + acceleration.cues + coasting.cues
    private val loadStart = 1 + roadCues.size
    private val coastStart = loadStart + acceleration.cues.size
    private const val IDLE_RPM = 650f
    private const val AUDIO_DISTANCE = 72.0
    private const val AUDIBLE_LEVEL = .008f

    private class DriveRamp(name: String, val frequencies: FloatArray) {
        val cues = Array(frequencies.size) { "frv_rev_${name}_$it" }
    }

    private class EngineMix(position: Vec3) {
        var lastPosition = position
        var speed = 0f
        var rpm = IDLE_RPM
        var poweredTicks = 0
        var gear = 1
        var load = 0f
        val layers = arrayOfNulls<EngineLoop>(cues.size)
        val levels = FloatArray(cues.size)
        val pitches = FloatArray(cues.size) { 1f }

        fun update(vehicle: FrvEntity, driving: Boolean) {
            val position = vehicle.position()
            val traveled = position.subtract(lastPosition).horizontalDistance()
            lastPosition = position
            // Use position updates so remote vehicles supply speed as well.
            if (traveled < 3.0) speed = Mth.lerp(.25f, speed, (traveled * 72.0).toFloat())
            poweredTicks = if (driving) poweredTicks + 1 else 0

            val shiftUp = when (gear) { 1 -> 25f; 2 -> 35f; 3 -> 54f; else -> Float.MAX_VALUE }
            val shiftDown = when (gear) { 2 -> 19f; 3 -> 31f; 4 -> 49f; else -> 0f }
            if (speed >= shiftUp) gear++
            else if (speed < shiftDown) gear--

            val underLoad = vehicle.forwardInputDown || vehicle.backInputDown || abs(vehicle.power) > .07f
            load = Mth.lerp(.37f, load, if (driving && underLoad) 1f else 0f)
            val fromSpeed = when (gear) {
                1 -> Mth.lerp(fraction(speed, 0f, 5f), 1850f, 2400f + 76f * speed)
                2 -> 800f + 69f * speed
                3 -> 350f + 60f * speed
                else -> -810f + 56.5f * speed
            }
            val targetRpm = when {
                !driving -> IDLE_RPM
                underLoad -> fromSpeed
                else -> Mth.lerp(fraction(speed, 0f, 46f), IDLE_RPM, fromSpeed * .72f)
            }
            rpm = Mth.lerp(if (targetRpm < rpm) .36f else .28f, rpm, targetRpm.coerceIn(IDLE_RPM, 5500f))
        }

        fun updateLevels(driving: Boolean, inVehicle: Boolean, grounded: Boolean) {
            levels.fill(0f)
            pitches[0] = if (inVehicle) 1f else .7937f
            if (driving) {
                // The original idle recording fades against RPM inside and speed outside.
                val idleBlend = if (inVehicle) {
                    curve(rpm, 1367f, 2044f, 3035f, 4700f, 1f, .327f, .012f, 0f)
                } else {
                    curve(speed, 16.33f, 23.39f, 30.355f, 47f, 1f, .510f, .012f, 0f)
                }
                val idleStart = if (inVehicle) 26f else 28f
                levels[0] = (if (inVehicle) .158f else .355f) *
                    idleBlend * fraction(poweredTicks.toFloat(), idleStart, idleStart + 5f)

                // The REV model takes a normalized pitch parameter driven by engine RPM.
                val engineSpeed = if (rpm < 3982.412f) {
                    .9399f * fraction(rpm, IDLE_RPM, 3982.412f)
                } else {
                    Mth.lerp(fraction(rpm, 3982.412f, 10000f), .9399f, 1f)
                }
                val driveBlend = smooth(fraction(rpm, 730f, 1950f))
                val volume = if (inVehicle) .24f else .40f
                setRampLevels(acceleration, loadStart, engineSpeed, volume * driveBlend * load)
                setRampLevels(coasting, coastStart, engineSpeed, volume * driveBlend * (1f - load))
            }
            if (grounded && speed > 1f) {
                val gain = .20f * smooth(fraction(speed, 1f, 16f))
                var lower = 0
                while (lower < roadBlends.size && speed >= roadBlends[lower].endInclusive) lower++
                if (lower == roadBlends.size) {
                    levels[1 + lower] = gain
                } else {
                    val range = roadBlends[lower]
                    val blend = smooth(fraction(speed, range.start, range.endInclusive))
                    levels[1 + lower] = gain * (1f - blend)
                    levels[2 + lower] = gain * blend
                }
            }
        }

        private fun setRampLevels(ramp: DriveRamp, start: Int, speed: Float, gain: Float) {
            if (gain <= AUDIBLE_LEVEL) return
            val frequencies = ramp.frequencies
            val frequency = Mth.lerp(speed, frequencies.first(), frequencies.last())
            var lower = 0
            while (lower < frequencies.lastIndex - 1 && frequency >= frequencies[lower + 1]) lower++
            val blend = smooth(fraction(frequency, frequencies[lower], frequencies[lower + 1]))
            levels[start + lower] = gain * (1f - blend)
            levels[start + lower + 1] = gain * blend
            pitches[start + lower] = frequency / frequencies[lower]
            pitches[start + lower + 1] = frequency / frequencies[lower + 1]
        }
    }

    @SubscribeEvent
    fun tick(event: net.minecraftforge.event.TickEvent.ClientTickEvent) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return
        val client = Minecraft.getInstance()
        val level = client.level
        val manager = client.soundManager
        val camera = client.gameRenderer.mainCamera.position
        engines.entries.removeIf { (vehicle, mix) ->
            val stale = vehicle.isRemoved || vehicle.isWreck ||
                vehicle.level() !== level || vehicle.position().distanceToSqr(camera) > AUDIO_DISTANCE * AUDIO_DISTANCE
            if (stale) mix.layers.forEach { it?.let(manager::stop) }
            stale
        }
        if (level == null || client.isPaused) return
        val checkChannels = level.gameTime % 20L == 0L
        for (vehicle in level.entitiesForRendering()) {
            if (vehicle !is FrvEntity || vehicle.isWreck ||
                vehicle.position().distanceToSqr(camera) > AUDIO_DISTANCE * AUDIO_DISTANCE) continue
            val driving = vehicle.getNthEntity(0) != null
            val inVehicle = client.player?.vehicle === vehicle
            val mix = engines[vehicle] ?: if (driving) EngineMix(vehicle.position()).also { engines[vehicle] = it }
                else continue
            mix.update(vehicle, driving)
            mix.updateLevels(driving, inVehicle, vehicle.onGround())
            for (index in cues.indices) {
                val layer = mix.layers[index]
                val target = mix.levels[index]
                val needsChannel = layer == null || layer.isStopped ||
                    checkChannels && !manager.isActive(layer)
                if (needsChannel) {
                    layer?.let(manager::stop)
                    mix.layers[index] = if (target > AUDIBLE_LEVEL) {
                        EngineLoop(vehicle, cues[index], target, mix.pitches[index]).also(manager::play)
                    } else null
                } else {
                    layer.targetVolume = target
                    layer.targetPitch = mix.pitches[index]
                }
            }
            if (!driving && mix.layers.all { it == null || it.isStopped }) engines.remove(vehicle)
        }
    }

    private fun fraction(value: Float, low: Float, high: Float) =
        ((value - low) / (high - low)).coerceIn(0f, 1f)

    private fun smooth(value: Float) = value * value * (3f - 2f * value)

    private fun curve(x: Float, a: Float, b: Float, c: Float, d: Float,
                      low: Float, first: Float, second: Float, high: Float) = when {
        x < b -> Mth.lerp(fraction(x, a, b), low, first)
        x < c -> Mth.lerp(fraction(x, b, c), first, second)
        else -> Mth.lerp(fraction(x, c, d), second, high)
    }

    private class EngineLoop(private val vehicle: FrvEntity, cue: String, var targetVolume: Float, var targetPitch: Float) :
        AbstractTickableSoundInstance(ModSounds.EVENTS.getValue(cue).get(), SoundSource.NEUTRAL, RandomSource.create()) {
        init {
            volume = .01f
            pitch = targetPitch
            looping = true
            delay = 0
            tick()
        }

        override fun tick() {
            if (vehicle.isRemoved) {
                stop()
                return
            }
            x = vehicle.x
            y = vehicle.y + .5
            z = vehicle.z
            volume = Mth.lerp(.30f, volume, targetVolume)
            pitch = Mth.lerp(.42f, pitch, targetPitch)
            if (volume < .007f && targetVolume < AUDIBLE_LEVEL) stop()
        }
    }
}
