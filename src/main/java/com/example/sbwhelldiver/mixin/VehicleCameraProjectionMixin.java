package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.example.sbwhelldiver.client.ShaderPackCompat;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class VehicleCameraProjectionMixin {
    @Shadow @Final private Camera mainCamera;

    @Inject(method = "bobHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;getCameraEntity()Lnet/minecraft/world/entity/Entity;"))
    private void helldivers$useShaderCompatibleVehicleCamera(PoseStack pose, float partialTick, CallbackInfo ci) {
        helldivers$clearVehicleProjection(pose);
    }

    @WrapMethod(method = "bobHurt")
    private void helldivers$clearVehicleProjectionAfterHurtBobbing(PoseStack pose, float partialTick,
                                                                 Operation<Void> original) {
        original.call(pose, partialTick);
        // SBW can cancel bobHurt at HEAD for damage that suppresses the hurt animation.
        helldivers$clearVehicleProjection(pose);
    }

    @Unique
    private void helldivers$clearVehicleProjection(PoseStack pose) {
        if (ClientEventHandler.vehiclePoseStack != pose) return;

        Entity viewer = mainCamera.getEntity();
        if (!ShaderPackCompat.INSTANCE.active()
                && (viewer == null || !(viewer.getRootVehicle() instanceof FrvEntity))) return;

        // This marker identifies the extra vehicle projection, separate from the actual seat camera.
        pose.popPose();
        ClientEventHandler.vehiclePoseStack = null;
    }
}
