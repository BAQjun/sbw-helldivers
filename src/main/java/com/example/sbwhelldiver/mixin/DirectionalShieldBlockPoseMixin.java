package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.item.DirectionalShieldItem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(HumanoidModel.class)
public abstract class DirectionalShieldBlockPoseMixin {
    @WrapOperation(
        method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
        at = @At(value = "INVOKE",
                 target = "Lnet/minecraft/world/entity/LivingEntity;getUsedItemHand()Lnet/minecraft/world/InteractionHand;")
    )
    private InteractionHand helldivers$useLeftArm(LivingEntity entity, Operation<InteractionHand> original) {
        if ((Object) this instanceof PlayerModel<?> model && model.leftArmPose == HumanoidModel.ArmPose.BLOCK
            && entity.getUseItem().getItem() instanceof DirectionalShieldItem) {
            // The model wears the emitter on the left regardless of the shield's inventory hand.
            return entity.getMainArm() == HumanoidArm.LEFT ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        }
        return original.call(entity);
    }
}
