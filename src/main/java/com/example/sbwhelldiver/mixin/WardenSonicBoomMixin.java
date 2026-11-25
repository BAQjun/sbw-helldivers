package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.entity.ShieldInterception;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.warden.SonicBoom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SonicBoom.class)
abstract class WardenSonicBoomMixin {
    @WrapOperation(method = "lambda$tick$2", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private static boolean helldivers$absorbSonicBoom(LivingEntity target, DamageSource source, float amount,
                                                     Operation<Boolean> original,
                                                     @Share("sonicBoomBlocked") LocalBooleanRef blocked) {
        boolean absorbed = ShieldInterception.INSTANCE.absorbSonicBoom(target, source, amount);
        blocked.set(absorbed);
        return !absorbed && original.call(target, source, amount);
    }

    // In Minecraft 1.20.1, the sonic boom pushes its target even if damage was canceled.
    @WrapWithCondition(method = "lambda$tick$2", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;push(DDD)V"))
    private static boolean helldivers$pushSonicBoom(LivingEntity target, double x, double y, double z,
                                                   @Share("sonicBoomBlocked") LocalBooleanRef blocked) {
        return !blocked.get();
    }
}
