package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.client.HellbombBlastVisual.Lighting
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.ParticleProvider
import net.minecraft.client.particle.ParticleRenderType
import net.minecraft.client.particle.SpriteSet
import net.minecraft.client.particle.TextureSheetParticle
import net.minecraft.client.renderer.LightTexture
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import kotlin.math.pow
import kotlin.math.roundToInt

internal class BlastParticle private constructor(
    level: ClientLevel, at: Vec3, velocity: Vec3, private val kind: Kind, size: Float,
    private val growth: Float, duration: Int, private var delay: Int, rotation: Float, sprites: SpriteSet,
    private val lighting: Lighting? = null, private val initialDensity: Float = 0f
) : TextureSheetParticle(level, at.x, at.y, at.z) {
    enum class Kind(val glowSprite: Boolean, val lit: Boolean, val hot: Int, val cool: Int, val opacity: Float) {
        EMBER(true, true, 0xFFF2B4, 0xFF4911, 1f),
        DUST(false, false, 0xA99680, 0x706354, .64f),
        SMOKE(false, false, 0x635047, 0x342E2D, .95f)
    }

    private var illumination = 0f

    init {
        xd = velocity.x
        yd = velocity.y
        zd = velocity.z
        hasPhysics = false
        friction = when (kind) {
            Kind.EMBER -> .945f
            Kind.DUST -> .91f
            Kind.SMOKE -> .938f
        }
        gravity = if (kind == Kind.EMBER) .15f else 0f
        lifetime = duration
        quadSize = size
        roll = rotation
        oRoll = rotation
        setSprite(sprites.get(if (kind.glowSprite) 1 else 0, 1))
    }

    override fun tick() {
        if (delay > 0) {
            delay--
            return
        }
        super.tick()
        quadSize += growth
        oRoll = roll
        if (!kind.glowSprite) roll += .012f
    }

    override fun render(buffer: VertexConsumer, camera: Camera, partial: Float) {
        if (delay > 0) return
        val elapsed = age + partial
        val progress = (elapsed / lifetime).coerceIn(0f, 1f)
        val fadeIn = when (kind) {
            Kind.EMBER -> 1f
            Kind.DUST -> (elapsed / 4f).coerceIn(0f, 1f)
            Kind.SMOKE -> Mth.lerp((elapsed / 9f).coerceIn(0f, 1f), initialDensity, 1f)
        }
        val fadeOut = when (kind) {
            Kind.EMBER -> (1f - progress).pow(1.2f)
            Kind.DUST -> ((1f - progress) / .64f).coerceIn(0f, 1f).pow(1.25f)
            Kind.SMOKE -> ((1f - progress) / .49f).coerceIn(0f, 1f).pow(1.25f)
        }
        setAlpha(kind.opacity * fadeIn * fadeOut)

        var white = 0f
        var warm = 0f
        if (lighting != null && !kind.lit) {
            val lightAge = lighting.age(level.gameTime, partial)
            val whiteStrength = lighting.white(lightAge)
            val warmStrength = lighting.warm(lightAge)
            if (whiteStrength > 0f || warmStrength > 0f) {
                val t = partial.toDouble()
                val falloff = lighting.falloff(Mth.lerp(t, xo, x), Mth.lerp(t, yo, y), Mth.lerp(t, zo, z))
                white = whiteStrength * falloff
                warm = warmStrength * falloff
            }
        }
        illumination = Mth.lerp(white, warm, 1f)
        fun channel(shift: Int, fire: Float, flash: Float): Float {
            val hot = (kind.hot shr shift) and 255
            val cool = (kind.cool shr shift) and 255
            val base = Mth.lerp(progress, hot.toFloat(), cool.toFloat()) / 255f
            return Mth.lerp(white, Mth.lerp(warm, base, fire), flash)
        }
        setColor(channel(16, 1f, 1f), channel(8, .64f, .98f), channel(0, .34f, .91f))
        super.render(buffer, camera, partial)
    }

    override fun getLightColor(partial: Float): Int {
        if (kind.lit) return LightTexture.FULL_BRIGHT
        val ambient = super.getLightColor(partial)
        if (illumination <= 0f) return ambient
        val blockLight = Mth.lerp(illumination, LightTexture.block(ambient).toFloat(), 15f).roundToInt()
        return LightTexture.pack(blockLight, LightTexture.sky(ambient))
    }

    override fun getRenderType() = ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT

    class Provider(private val sprites: SpriteSet) : ParticleProvider<SimpleParticleType> {
        init {
            registeredSprites = sprites
        }

        override fun createParticle(type: SimpleParticleType, level: ClientLevel, x: Double, y: Double, z: Double,
                                    vx: Double, vy: Double, vz: Double) =
            BlastParticle(level, Vec3(x, y, z), Vec3(vx, vy, vz), Kind.SMOKE, 2f, .15f, 24, 0, 0f, sprites)
    }

    companion object {
        private var registeredSprites: SpriteSet? = null

        fun emit(level: ClientLevel, kind: Kind, at: Vec3, velocity: Vec3, size: Float, growth: Float,
                 duration: Int, delay: Int, rotation: Float, lighting: Lighting, initialDensity: Float) {
            val sprites = registeredSprites ?: return
            Minecraft.getInstance().particleEngine.add(
                BlastParticle(level, at, velocity, kind, size, growth, duration, delay, rotation, sprites,
                    lighting, initialDensity))
        }
    }
}
