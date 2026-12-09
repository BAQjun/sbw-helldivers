package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.client.DirectionalShieldVisual;
import com.example.sbwhelldiver.client.DirectionalShieldArmBlend;
import net.minecraft.client.player.LocalPlayer;
import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class DirectionalShieldPlayerArmMixin {
    @Inject(method = "renderLeftHand", at = @At("HEAD"), cancellable = true)
    private void helldivers$replaceGunArm(PoseStack pose, MultiBufferSource buffers, int light,
                                          AbstractClientPlayer player, CallbackInfo ci) {
        if (BallisticShieldVisual.supplantLeftArm(player) ||
            (player instanceof LocalPlayer local && DirectionalShieldArmBlend.replaceTaczArm(local, pose))) ci.cancel();
    }

    @Inject(method = "renderLeftHand", at = @At("TAIL"))
    private void helldivers$drawShield(PoseStack pose, MultiBufferSource buffers, int light,
                                       AbstractClientPlayer player, CallbackInfo ci) {
        PlayerRenderer renderer = (PlayerRenderer) (Object) this;
        DirectionalShieldVisual.gunLeftArm(player, renderer.getModel().leftArm, pose, buffers, light);
    }
}
