package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.network.HellbombBlastPacket
import com.example.sbwhelldiver.network.HellbombBlastPacket.Variant
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundSource
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

internal object HellbombBlastVisual {
    fun receive(packet: HellbombBlastPacket) {
        val mc = Minecraft.getInstance()
        val world = mc.level ?: return
        val origin = packet.origin
        fun playBlast(id: String, delay: Int = 0) {
            val sound = ModSounds.EVENTS.getValue("sfx_hellbomb_$id").get()
            if (delay == 0) {
                world.playLocalSound(origin.x, origin.y, origin.z, sound, SoundSource.BLOCKS, 1f, 1f, false)
            } else {
                mc.soundManager.playDelayed(SimpleSoundInstance(sound, SoundSource.BLOCKS, 1f, 1f,
                    world.random, origin.x, origin.y, origin.z), delay)
            }
        }
        when (packet.variant) {
            Variant.FIXED_HELLBOMB -> {
                // Use the heavy Hellbomb family impact and its staggered tails for the world blast.
                playBlast("pack_blast")
                playBlast("pack_blast_close")
                playBlast("pack_blast_low", 2)
                playBlast("pack_blast_tail", 11)
                playBlast("pack_blast_echo", 26)
            }
            Variant.PORTABLE_HELLBOMB -> {
                playBlast("pack_blast")
                playBlast("pack_blast_close")
                playBlast("pack_blast_low")
                playBlast("pack_blast_tail")
                playBlast("pack_blast_echo")
            }
            else -> Unit
        }

        val profile = profile(packet.variant)
        val random = Random(origin.hashCode() xor world.gameTime.toInt())
        val floor = packet.groundY.takeIf { origin.y - it in -.15..3.0 }
        val lighting = Lighting(origin.add(0.0, 1.10 * profile.scale, 0.0), world.gameTime, profile)
        HellbombFlashVisual.add(world, origin, floor, profile, lighting, random)
        spawnDebris(world, origin, floor, profile, lighting, random)
    }

    data class Profile(
        val scale: Double, val lift: Double, val lightRadius: Int, val fireTicks: Float,
        val flashTimeScale: Float = 1f, val smokeTimeScale: Double = 1.0,
        val horizontalSpread: Double = 1.0, val flameAspect: Double = 1.0, val flameCoolingOffset: Float = 0f
    )

    class Lighting(val center: Vec3, val start: Long, private val profile: Profile) {
        private val radiusSquared = (profile.lightRadius * .67).pow(2)

        fun age(gameTime: Long, partial: Float) = (gameTime - start + partial).coerceAtLeast(0f)

        fun white(age: Float): Float {
            val t = ((age / profile.flashTimeScale - .8f) / 6f).coerceIn(0f, 1f)
            return 1f - t * t * (3f - 2f * t)
        }

        fun warm(age: Float) = .44f * (1f - age / profile.fireTicks).coerceIn(0f, 1f).pow(1.6f)

        fun falloff(x: Double, y: Double, z: Double): Float {
            val radial = (1.0 - center.distanceToSqr(x, y, z) / radiusSquared).coerceAtLeast(0.0).toFloat()
            return radial * radial
        }
    }

    private fun profile(variant: Variant): Profile = when (variant) {
        Variant.FIXED_HELLBOMB -> Profile(1.05, 1.0, 36, 42f)
        Variant.PORTABLE_HELLBOMB -> Profile(1.0, .9, 35, 40f)
        Variant.EAGLE_500KG -> Profile(.86, 1.32, 30, 36f)
        Variant.SOLO_SILO -> Profile(.52, .9, 14, 28f)
        Variant.C4 -> Profile(.37, .52, 10, 15f, flashTimeScale = .59f, smokeTimeScale = .56)
        Variant.CANNON_IMPACT -> Profile(.30, .75, 8, 13f, flashTimeScale = .52f, smokeTimeScale = .47)
        Variant.MORTAR_IMPACT -> Profile(.39, 1.12, 11, 18f, flashTimeScale = .64f, smokeTimeScale = .60)
        Variant.BOMB_IMPACT -> Profile(.48, .96, 13, 22f, flashTimeScale = .72f, smokeTimeScale = .72)
        Variant.NAPALM_IMPACT -> Profile(.47, .48, 13, 26f, flashTimeScale = .59f, smokeTimeScale = .76,
            horizontalSpread = 1.65, flameAspect = .72, flameCoolingOffset = .13f)
    }

    private fun spawnDebris(world: ClientLevel, origin: Vec3, floor: Double?, profile: Profile,
                            lighting: Lighting, random: Random) {
        val scale = profile.scale
        fun emit(kind: BlastParticle.Kind, at: Vec3, velocity: Vec3, size: Double, growth: Double,
                 duration: Int, delay: Int, initialDensity: Float = 0f) {
            BlastParticle.emit(world, kind, at, velocity.scale(scale), (size * scale).toFloat(),
                (growth * scale).toFloat(), duration, delay, random.nextFloat() * (2f * PI.toFloat()),
                lighting, initialDensity)
        }

        val emberCount = (21 * scale).roundToInt()
        val emberPhase = random.nextDouble(2 * PI)
        repeat(emberCount) { index ->
            val bearing = emberPhase + 2 * PI * (index + random.nextDouble()) / emberCount
            val direction = Vec3(cos(bearing), 0.0, sin(bearing))
            val position = origin.add(direction.scale(random.nextDouble(.25, 1.4) * scale))
                .add(0.0, random.nextDouble(.35, 1.9) * scale, 0.0)
            emit(BlastParticle.Kind.EMBER, position,
                direction.scale(random.nextDouble(.77, 1.6)).add(0.0, random.nextDouble(.35, 1.12), 0.0),
                random.nextDouble(.07, .22), 0.0, random.nextInt(17, 34), random.nextInt(0, 5))
        }

        if (floor != null) {
            val dustCount = (18 * scale).roundToInt()
            val dustPhase = random.nextDouble(2 * PI)
            repeat(dustCount) { index ->
                val bearing = dustPhase + 2 * PI * (index + random.nextDouble()) / dustCount
                val direction = Vec3(cos(bearing), 0.0, sin(bearing))
                val edge = index % 3 == 0
                val distance = if (edge) random.nextDouble(6.2, 9.0) else random.nextDouble(2.0, 4.6)
                val offset = distance * scale * profile.horizontalSpread
                val x = origin.x + direction.x * offset
                val z = origin.z + direction.z * offset
                val sample = BlockPos.containing(x, floor, z)
                if (!world.hasChunk(sample.x shr 4, sample.z shr 4)) return@repeat
                val surface = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sample.x, sample.z)
                val y = if (abs(surface - floor) <= 3.0) surface.toDouble() else floor
                emit(BlastParticle.Kind.DUST, Vec3(x, y + .38 * scale, z),
                    direction.scale(random.nextDouble(.66, 1.25)).add(0.0, random.nextDouble(.02, .07), 0.0),
                    random.nextDouble(1.25, 2.55), .047, (random.nextInt(54, 80) * profile.smokeTimeScale).roundToInt(),
                    if (edge) random.nextInt(5, 9) else random.nextInt(0, 4))
            }
        }

        val smokeCount = (23 * scale).roundToInt()
        val smokePhase = random.nextDouble(2 * PI)
        repeat(smokeCount) { index ->
            val bearing = smokePhase + 2 * PI * (index + random.nextDouble()) / smokeCount
            val direction = Vec3(cos(bearing), 0.0, sin(bearing))
            val initial = index % 4 == 0
            val skirt = index % 3 == 0
            val height = when {
                initial -> random.nextDouble(.85, 2.8)
                skirt -> random.nextDouble(1.3, 3.5)
                else -> random.nextDouble(3.3, 7.0)
            }
            val radius = when {
                initial -> random.nextDouble(1.55, 3.75)
                skirt -> random.nextDouble(2.8, 6.5)
                else -> random.nextDouble(.30, 3.9)
            }
            val rise = if (skirt) random.nextDouble(.07, .25) else random.nextDouble(.33, .64) * profile.lift
            emit(BlastParticle.Kind.SMOKE,
                origin.add(direction.scale(radius * scale * profile.horizontalSpread))
                    .add(0.0, height * scale * profile.lift, 0.0),
                direction.scale(random.nextDouble(.11, .31) * profile.horizontalSpread).add(0.0, rise, 0.0),
                random.nextDouble(2.25, 4.05), .039,
                ((random.nextInt(100, 155) + (22 * scale).roundToInt()) * profile.smokeTimeScale).roundToInt(),
                if (initial) 0 else (random.nextInt(7, 19) * profile.flashTimeScale).roundToInt() + if (skirt) 0 else 5,
                if (initial) .50f else 0f)
        }
    }
}
