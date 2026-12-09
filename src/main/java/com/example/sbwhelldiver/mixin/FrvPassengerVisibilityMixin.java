package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntityRenderer.class)
public abstract class FrvPassengerVisibilityMixin {
    @WrapOperation(
        method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At(value = "INVOKE",
                 target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;setupRotations(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V")
    )
    private void helldivers$keepPassengersVisible(LivingEntityRenderer<?, ?> renderer, LivingEntity rider,
                                                PoseStack pose, float bob, float bodyYaw, float partialTick,
                                                float scale, Operation<Void> original) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (!ClientEventHandler.zoomVehicle || minecraft.options.getCameraType().isFirstPerson()
            || player == null || !(player.getRootVehicle() instanceof FrvEntity frv)
            || rider.getRootVehicle() != frv || !frv.isGunner(player)) {
            original.call(renderer, rider, pose, bob, bodyYaw, partialTick, scale);
            return;
        }

        // SBW checks the zoom flag here to hide all occupants, including in third person.
        ClientEventHandler.zoomVehicle = false;
        try {
            original.call(renderer, rider, pose, bob, bodyYaw, partialTick, scale);
        } finally {
            ClientEventHandler.zoomVehicle = true;
        }
    }
}
