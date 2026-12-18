package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.entity.FrvEntity;
import com.example.sbwhelldiver.item.DirectionalShieldItem;
import com.example.sbwhelldiver.item.BallisticShieldItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
public abstract class DirectionalShieldItemLayerMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void helldivers$skipEquippedShield(LivingEntity entity, ItemStack stack, ItemDisplayContext context,
                                              HumanoidArm arm, PoseStack pose, MultiBufferSource buffers,
                                              int light, CallbackInfo ci) {
        if (FrvEntity.isOperatingMountedWeapon(entity) ||
            (entity instanceof AbstractClientPlayer &&
                (stack.getItem() instanceof DirectionalShieldItem || stack.getItem() instanceof BallisticShieldItem))) {
            ci.cancel();
        }
    }
}
