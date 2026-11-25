package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// PlayerModel finishes after the gun animation hooks on HumanoidModel.
@Mixin(PlayerModel.class)
public abstract class BallisticShieldArmPoseMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void helldivers$shieldArm(LivingEntity entity, float swing, float amount, float age,
                                      float yaw, float pitch, CallbackInfo ci) {
        if (entity instanceof AbstractClientPlayer player && (Object) this instanceof PlayerModel<?> model) {
            BallisticShieldVisual.thirdPersonArm(player, model, age - player.tickCount);
        }
    }
}
