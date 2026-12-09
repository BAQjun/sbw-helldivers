package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.client.renderer.projectile.BasicProjectileRenderer
import com.example.sbwhelldiver.entity.SentryRocketEntity
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.resources.ResourceLocation

internal object SuperbWarfareRenderApi {
    private val thermalBrightener by lazy {
        // SBW 0.8.10 applies thermal imaging through its scene renderer.
        try {
            Class.forName("com.atsuishio.superbwarfare.client.renderer.SmartTextureBrightener")
                .getMethod("getSmartBrightenedTexture", ResourceLocation::class.java, Float::class.javaPrimitiveType)
        } catch (_: ClassNotFoundException) {
            null
        }
    }

    private val rocketRendererConstructor by lazy {
        val renderer = BasicProjectileRenderer::class.java
        val context = EntityRendererProvider.Context::class.java
        try {
            renderer.getConstructor(context, Float::class.javaPrimitiveType)
        } catch (_: NoSuchMethodException) {
            renderer.getConstructor(context)
        }
    }

    fun thermalTexture(texture: ResourceLocation): ResourceLocation =
        thermalBrightener?.invoke(null, texture, 3f) as? ResourceLocation ?: texture

    @Suppress("UNCHECKED_CAST")
    fun sentryRocketRenderer(context: EntityRendererProvider.Context): BasicProjectileRenderer<SentryRocketEntity> {
        val constructor = rocketRendererConstructor
        val renderer = if (constructor.parameterCount == 2) constructor.newInstance(context, 1f)
                       else constructor.newInstance(context)
        return renderer as BasicProjectileRenderer<SentryRocketEntity>
    }
}
