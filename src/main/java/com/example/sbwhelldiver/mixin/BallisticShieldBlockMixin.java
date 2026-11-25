package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.item.BallisticShield;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class BallisticShieldBlockMixin {
    @Inject(method = "isDamageSourceBlocked", at = @At("RETURN"), cancellable = true)
    private void helldivers$ballisticBlock(DamageSource source, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() && (Object) this instanceof Player player && BallisticShield.blocks(player, source)) {
            result.setReturnValue(true);
        }
    }
}
