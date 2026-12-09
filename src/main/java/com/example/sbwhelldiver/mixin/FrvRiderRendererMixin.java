package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.client.ShieldPoseSettings;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class FrvRiderRendererMixin {
    @Inject(method = "scale(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;F)V",
        at = @At("TAIL"))
    private void helldivers$fitFrvCabin(AbstractClientPlayer player, PoseStack pose, float partialTick, CallbackInfo ci) {
        if (player.getVehicle() instanceof FrvEntity vehicle && !vehicle.isGunner(player)) {
            float lean = vehicle.passengerWindowLean(player, partialTick);
            double passengerLift = vehicle.windowSide(player) == 0 ? 0 : ShieldPoseSettings.frvPassengerLift(lean);
            // The player renderer's Y axis points down.
            pose.translate(0, (.13 - passengerLift) / .9375, 0);
            if (lean > 0f) {
                float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
                float delta = (vehicle.getYaw(partialTick) - bodyYaw) * Mth.DEG_TO_RAD;
                // The entity follows the head for firing. Pull the model root back toward the seat.
                double inset = -.54 * lean * vehicle.windowSide(player) / .9375;
                pose.translate(inset * Mth.cos(delta), FrvEntity.WINDOW_LEAN_RISE * lean / .9375,
                    -inset * Mth.sin(delta));
            }
            pose.scale(.87f, .87f, .87f);
        }
    }
}

