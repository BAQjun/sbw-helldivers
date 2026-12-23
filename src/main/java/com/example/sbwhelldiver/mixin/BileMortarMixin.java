package com.example.sbwhelldiver.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.example.sbwhelldiver.entity.BastionEntity;
import com.example.sbwhelldiver.entity.PatriotEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Pseudo
@Mixin(targets = "com.termicraft.entity.BileSpewerMortar", remap = false)
abstract class BileMortarMixin {
    @Shadow(remap = false)
    public static float splashDamageFor(Difficulty difficulty) { throw new AssertionError(); }

    @WrapOperation(method = "onHitEntity", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean helldivers$direct(LivingEntity target, DamageSource source, float amount, Operation<Boolean> hurt) {
        Entity vehicle = target.getVehicle();
        // Termicraft excludes the direct victim from splash. CrewProtection halves player damage once.
        if (target instanceof ServerPlayer && !(vehicle instanceof PatriotEntity || vehicle instanceof BastionEntity)) {
            amount = Math.min(amount, splashDamageFor(target.level().getDifficulty()));
        }
        return amount > 0 && hurt.call(target, source, amount);
    }

    @ModifyConstant(method = "detonate", constant = @Constant(doubleValue = 16.0), require = 0)
    private double helldivers$radiusSquared(double original) { return 64.0; }

    @ModifyConstant(method = "detonate", constant = @Constant(doubleValue = 8.0), require = 0)
    private double helldivers$boxWidth(double original) { return 16.0; }

    @WrapOperation(method = "detonate", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean helldivers$splash(LivingEntity target, DamageSource source, float amount,
                                      Operation<Boolean> hurt, @Local(argsOnly = true) Vec3 center) {
        double distance = Math.sqrt(target.getBoundingBox().distanceToSqr(center));
        float scaled = amount * (float)Math.clamp((8.0 - distance) / 7.0, 0.0, 1.0);
        return scaled > 0 && hurt.call(target, source, scaled);
    }
}
