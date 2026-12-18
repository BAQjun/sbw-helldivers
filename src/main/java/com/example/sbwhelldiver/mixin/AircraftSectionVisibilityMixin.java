package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.entity.EagleEntity;
import com.example.sbwhelldiver.entity.PelicanDeliveryEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class AircraftSectionVisibilityMixin {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"), require = 1)
    private boolean helldivers$renderAircraftBeforeTerrainCompilation(
        LevelRenderer renderer, BlockPos pos, Operation<Boolean> original, @Local Entity entity) {
        // Aircraft can enter view before the terrain at the entity position is compiled.
        return entity instanceof EagleEntity || entity instanceof PelicanDeliveryEntity || original.call(renderer, pos);
    }
}
