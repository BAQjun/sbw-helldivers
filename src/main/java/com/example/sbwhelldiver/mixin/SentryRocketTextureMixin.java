package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.client.renderer.projectile.BasicProjectileRenderer;
import com.example.sbwhelldiver.entity.SentryRocketEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BasicProjectileRenderer.class, remap = false)
abstract class SentryRocketTextureMixin {
    @Unique
    private static final ResourceLocation helldivers$rocketTexture =
        ResourceLocation.fromNamespaceAndPath("superbwarfare", "textures/bedrock/projectile/small_rocket.png");

    @Inject(method = "getTextureLocation(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/resources/ResourceLocation;",
        at = @At("HEAD"), cancellable = true)
    private void helldivers$texture(Entity projectile, CallbackInfoReturnable<ResourceLocation> callback) {
        if (projectile instanceof SentryRocketEntity) callback.setReturnValue(helldivers$rocketTexture);
    }
}
