package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.example.sbwhelldiver.client.DirectionalShieldArmBlend;
import com.example.sbwhelldiver.item.BallisticShield;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.item.GunItemRendererWrapper", remap = false)
public abstract class TaczBallisticShieldMixin {
    @Inject(method = "renderFirstPerson", at = @At("HEAD"))
    private void helldivers$lowerGun(LocalPlayer player, ItemStack stack, ItemDisplayContext context,
                                     PoseStack pose, MultiBufferSource buffers, int light, float partial, CallbackInfo ci) {
        DirectionalShieldArmBlend.taczPass(player, true);
        if (!BallisticShield.INSTANCE.canAim(player)) return;
        pose.pushPose();
        BallisticShieldVisual.weaponPose(player, partial, pose);
    }

    @Inject(method = "renderFirstPerson", at = @At("RETURN"))
    private void helldivers$restoreGunPose(LocalPlayer player, ItemStack stack, ItemDisplayContext context,
                                           PoseStack pose, MultiBufferSource buffers, int light, float partial, CallbackInfo ci) {
        DirectionalShieldArmBlend.taczPass(player, false);
        if (BallisticShield.INSTANCE.canAim(player)) pose.popPose();
    }
}
