package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.item.gun.GunItem;
import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.example.sbwhelldiver.item.BallisticShield;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class BallisticShieldHandsMixin {
    // Draw after gun renderers and their scope passes have finished using the hand buffers.
    @Inject(method = "renderHandsWithItems", at = @At("RETURN"))
    private void helldivers$renderShield(float partial, PoseStack pose, MultiBufferSource.BufferSource buffers,
                                         LocalPlayer player, int light, CallbackInfo ci) {
        if (BallisticShieldVisual.renderHands(player, partial, pose, buffers, light)) {
            buffers.endBatch();
        }
    }

    @Inject(method = "renderArmWithItem", at = @At("HEAD"))
    private void helldivers$lowerGun(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand,
                                     float swing, ItemStack stack, float equip, PoseStack pose,
                                     MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (player instanceof LocalPlayer local && hand == InteractionHand.MAIN_HAND && stack.getItem() instanceof GunItem
            && BallisticShield.INSTANCE.canAim(player)) {
            pose.pushPose();
            BallisticShieldVisual.weaponPose(local, partial, pose);
        }
    }

    @Inject(method = "renderArmWithItem", at = @At("RETURN"))
    private void helldivers$restoreGunPose(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand,
                                           float swing, ItemStack stack, float equip, PoseStack pose,
                                           MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (player instanceof LocalPlayer && hand == InteractionHand.MAIN_HAND && stack.getItem() instanceof GunItem
            && BallisticShield.INSTANCE.canAim(player)) pose.popPose();
    }
}
