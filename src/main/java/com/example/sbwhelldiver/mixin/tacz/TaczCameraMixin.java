package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.example.sbwhelldiver.entity.HmgEmplacementEntity;
import com.example.sbwhelldiver.entity.PlayerHellpodEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** TACZ also smooths FOV with an empty hand; mounted sights own their camera. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.event.CameraSetupEvent", remap = false)
public abstract class TaczCameraMixin {
    @Inject(method = {"applyScopeMagnification", "applyGunModelFovModifying",
            "applyLevelCameraAnimation", "applyItemInHandCameraAnimation"},
            at = @At("HEAD"), cancellable = true)
    private static void helldivers$shieldSight(CallbackInfo ci) {
        if (BallisticShieldVisual.shieldSight()) ci.cancel();
    }

    @WrapOperation(method = "applyLevelCameraAnimation", at = @At(value = "INVOKE",
        target = "Lcom/tacz/guns/client/renderer/item/AnimateGeoItemRenderer;applyLevelCameraAnimation(Lnet/neoforged/neoforge/client/event/ViewportEvent$ComputeCameraAngles;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/player/LocalPlayer;)V"),
        require = 0)
    private static void helldivers$keepShieldCameraLevel(AnimateGeoItemRenderer renderer,
            ViewportEvent.ComputeCameraAngles angles, ItemStack gun, LocalPlayer player, Operation<Void> original) {
        float roll = angles.getRoll();
        original.call(renderer, angles, gun, player);
        if (BallisticShieldVisual.isAimingWithShieldInThirdPerson()) {
            angles.setRoll(roll);
        }
    }

    @Inject(method = {"applyScopeMagnification", "applyGunModelFovModifying",
            "applyLevelCameraAnimation", "applyItemInHandCameraAnimation",
            "applyCameraRecoil", "onComputeMovementFov"}, at = @At("HEAD"), cancellable = true)
    private static void helldivers$camera(CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player != null && (player.getVehicle() instanceof HmgEmplacementEntity || player.getVehicle() instanceof PlayerHellpodEntity)) ci.cancel();
    }
}
