package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.client.HellbombBlastVisual.Lighting
import com.example.sbwhelldiver.client.HellbombBlastVisual.Profile
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import org.joml.Vector3f
import java.lang.ref.WeakReference
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
internal object HellbombFlashVisual {
    private val flash = RenderType.entityTranslucentEmissive(texture("blast_glow", "particle"))
    private val flame = RenderType.entityTranslucentEmissive(texture("blast_fire"))
    private val buffers = MultiBufferSource.immediate(ByteBufferBuilder(4096))
    private var level: WeakReference<ClientLevel>? = null
    private val bursts = ArrayList<Burst>()

    private data class Lobe(val angle: Double, val reach: Double, val height: Double, val size: Double, val delay: Float)
    private data class MovingLobe(val source: Lobe, val point: Vec3, val elapsed: Float, val distanceSquared: Double)
    private data class Burst(
        val lighting: Lighting, val profile: Profile, val lobes: List<Lobe>,
        val groundFlash: HellbombGroundFlash?
    )

    private fun texture(name: String, folder: String = "effect") =
        ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/$folder/$name.png")

    fun add(world: ClientLevel, origin: Vec3, floor: Double?, profile: Profile, lighting: Lighting, random: Random) {
        selectLevel(world)
        val count = (13 * profile.scale).roundToInt()
        val phase = random.nextDouble(2 * PI)
        val lobes = List(count) { index ->
            val angle = phase + 2 * PI * (index + random.nextDouble()) / count
            val upper = index % 3 != 0
            Lobe(angle, random.nextDouble(if (upper) 1.2 else 3.8, if (upper) 6.0 else 9.6),
                random.nextDouble(if (upper) 4.7 else .35, if (upper) 10.7 else 3.2),
                random.nextDouble(1.6, 3.25), random.nextFloat() * 3.6f)
        }
        bursts.removeAll { world.gameTime - it.lighting.start >= ceil(it.profile.fireTicks).toLong() + 1 }
        if (bursts.size >= 16) {
            val smallest = bursts.indices.minBy { bursts[it].profile.scale }
            if (bursts[smallest].profile.scale > profile.scale) return
            bursts.removeAt(smallest)
        }
        val groundFlash = floor?.let { HellbombGroundFlash.capture(world, origin, it, profile.lightRadius) }
        bursts.add(Burst(lighting, profile, lobes, groundFlash))
    }

    private fun selectLevel(world: ClientLevel?) {
        if (world === level?.get()) return
        bursts.clear()
        level = world?.let { WeakReference(it) }
    }

    @SubscribeEvent
    fun render(event: RenderLevelStageEvent) {
        if (event.stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ShaderPackCompat.shadowPass()) return
        val world = Minecraft.getInstance().level
        selectLevel(world)
        if (world == null || bursts.isEmpty()) return
        bursts.removeAll { world.gameTime - it.lighting.start >= ceil(it.profile.fireTicks).toLong() + 1 }
        if (bursts.isEmpty()) return

        val partial = event.partialTick.getGameTimeDeltaPartialTick(false)
        val eye = event.camera.position
        val rotation = event.camera.rotation()
        val right = rotation.transform(Vector3f(1f, 0f, 0f)).let { Vec3(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }
        val up = rotation.transform(Vector3f(0f, 1f, 0f)).let { Vec3(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }

        fun billboard(vertices: VertexConsumer, at: Vec3, size: Double, color: Int, opacity: Float,
                      angle: Double = 0.0, aspect: Double = 1.0) {
            if (opacity <= .015f) return
            val horizontal = right.scale(cos(angle) * size).add(up.scale(sin(angle) * size))
            val vertical = up.scale(cos(angle) * size * aspect).subtract(right.scale(sin(angle) * size * aspect))
            warpQuad(vertices, event.poseStack.last(), at.subtract(eye), horizontal, vertical, color, opacity)
        }

        val groundBuffer = buffers.getBuffer(BlastRenderTypes.GROUND_LIGHT)
        for (burst in bursts) {
            val age = burst.lighting.age(world.gameTime, partial)
            val groundAge = age / burst.profile.flashTimeScale
            if (groundAge < HellbombGroundFlash.DURATION) {
                burst.groundFlash?.draw(groundBuffer, event.poseStack.last(), eye, groundAge, burst.lighting.white(age))
            }
        }
        buffers.endBatch(BlastRenderTypes.GROUND_LIGHT)

        val flameBuffer = buffers.getBuffer(flame)
        // Fire stays in world space and is depth-tested against the scene.
        for (burst in bursts.sortedByDescending { it.lighting.center.distanceToSqr(eye) }) {
            val age = burst.lighting.age(world.gameTime, partial)
            val scale = burst.profile.scale
            val lift = burst.profile.lift
            val spread = burst.profile.horizontalSpread
            val flameAspect = burst.profile.flameAspect
            val coolingOffset = burst.profile.flameCoolingOffset
            val fireTicks = burst.profile.fireTicks
            val progress = (age / fireTicks).coerceIn(0f, 1f)
            val center = burst.lighting.center.add(0.0, (1.0 - exp(-age / 8.0)) * 5.0 * lift * scale, 0.0)
            val bodySize = (2.7 + 3.4 * (1.0 - exp(-age / 3.8)) + progress) * scale
            billboard(flameBuffer, center, bodySize, heatColor(progress + coolingOffset),
                ((age + 1f) / 2f).coerceAtMost(1f) * fade(age, fireTicks),
                aspect = (1.05 + .2 * lift) * flameAspect)

            val movingLobes = burst.lobes.mapNotNull { lobe ->
                val elapsed = age - lobe.delay
                if (elapsed < 0f) return@mapNotNull null
                val travel = 1.0 - exp(-elapsed / 6.0)
                val radius = (.75 + lobe.reach * travel) * scale * spread
                val point = burst.lighting.center.add(cos(lobe.angle) * radius,
                    (.35 + lobe.height * travel * lift) * scale, sin(lobe.angle) * radius)
                MovingLobe(lobe, point, elapsed, point.distanceToSqr(eye))
            }.sortedByDescending { it.distanceSquared }
            for ((lobe, point, elapsed) in movingLobes) {
                val lobeProgress = elapsed / fireTicks
                val size = (lobe.size + 1.85 * (1.0 - exp(-elapsed / 4.0)) + .4 * lobeProgress) * scale
                val alpha = ((elapsed + .5f) / 2.8f).coerceAtMost(1f) * fade(elapsed, fireTicks - lobe.delay)
                billboard(flameBuffer, point, size, heatColor(lobeProgress + .12f + coolingOffset),
                    alpha, lobe.angle + elapsed * .035, 1.13 * flameAspect)
            }
        }
        buffers.endBatch(flame)

        val flashBuffer = buffers.getBuffer(flash)
        for (burst in bursts) {
            val age = burst.lighting.age(world.gameTime, partial)
            val scale = burst.profile.scale
            val white = burst.lighting.white(age)
            val haloSize = (7.0 + 7.0 * (1.0 - exp(-age / 1.6))) * scale
            billboard(flashBuffer, burst.lighting.center, haloSize, 0xFFD39A, .48f * white)
            billboard(flashBuffer, burst.lighting.center, (3.65 + age * .56) * scale, 0xFFFFFA, white)
        }
        buffers.endBatch(flash)
    }

    private fun heatColor(progress: Float): Int {
        val cooling = progress.coerceIn(0f, 1f)
        val green = (255 - cooling * 163).roundToInt()
        val blue = (223 - cooling * 204).roundToInt()
        return (255 shl 16) or (green shl 8) or blue
    }

    private fun fade(age: Float, length: Float): Float {
        val hold = length * .16f
        return ((length - age) / (length - hold)).coerceIn(0f, 1f).pow(1.2f)
    }
}
