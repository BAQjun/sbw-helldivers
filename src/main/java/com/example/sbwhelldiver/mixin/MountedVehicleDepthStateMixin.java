package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.example.sbwhelldiver.client.ShaderPackCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GameRenderer.class, priority = 1100)
public abstract class MountedVehicleDepthStateMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void helldivers$restoreDepthBeforeMountedWorldRender(CallbackInfo ci) {
        Entity viewer = Minecraft.getInstance().getCameraEntity();
        if (viewer == null || !viewer.isPassenger() || !(viewer.getRootVehicle() instanceof VehicleEntity)
                || !ShaderPackCompat.INSTANCE.active()) return;

        // SBW vehicle overlays can leave depth writes disabled in the preceding frame.
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }
}
