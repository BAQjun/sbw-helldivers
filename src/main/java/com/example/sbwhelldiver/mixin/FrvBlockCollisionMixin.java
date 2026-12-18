package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleMotionUtils;
import com.atsuishio.superbwarfare.tools.OBB;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.example.sbwhelldiver.entity.BastionEntity;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = VehicleMotionUtils.class, remap = false)
abstract class FrvBlockCollisionMixin {
    private static final double BASTION_STRIKE_SPEED = 0.10;

    // SBW tests squared speed first, then subtracts the relative speed threshold in damage calculations.
    @ModifyConstant(method = "crushEntities", constant = @Constant(doubleValue = 0.09))
    private static double helldivers$bastionMinimumSpeedSquared(double original, VehicleEntity vehicle) {
        return vehicle instanceof BastionEntity ? BASTION_STRIKE_SPEED * BASTION_STRIKE_SPEED : original;
    }

    @ModifyConstant(method = "crushEntities", constant = @Constant(doubleValue = 0.3))
    private static double helldivers$bastionStrikeThreshold(double original, VehicleEntity vehicle) {
        return vehicle instanceof BastionEntity ? BASTION_STRIKE_SPEED : original;
    }

    @ModifyConstant(method = "crushEntities", constant = {@Constant(intValue = 80), @Constant(intValue = 60)})
    private static int helldivers$bastionStrikeDamage(int original, VehicleEntity vehicle) {
        return vehicle instanceof BastionEntity ? original * 2 : original;
    }

    @ModifyConstant(method = "crushEntities", constant = @Constant(doubleValue = 0.8))
    private static double helldivers$bastionImpactImpulse(double original, VehicleEntity vehicle) {
        return vehicle instanceof BastionEntity ? original * 0.15 : original;
    }

    @WrapOperation(method = "crushEntities", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/tools/DamageHandlerKt;forceHurt(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private static boolean helldivers$softenBastionHurtKnockback(Entity target, DamageSource source, float damage,
                                                               Operation<Boolean> original, VehicleEntity vehicle) {
        if (!(vehicle instanceof BastionEntity)) return original.call(target, source, damage);

        Vec3 before = target.getDeltaMovement();
        boolean damaged = original.call(target, source, damage);
        if (damaged) {
            // Hurt recoil is applied separately from SBW's collision impulse.
            Vec3 recoil = target.getDeltaMovement().subtract(before);
            target.setDeltaMovement(before.add(recoil.x * 0.2, 0.0, recoil.z * 0.2));
        }
        return damaged;
    }

    @ModifyExpressionValue(method = "crushEntities", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;getCombinedAABB()Lnet/minecraft/world/phys/AABB;"))
    private static AABB helldivers$includeNextHullPosition(AABB bounds, VehicleEntity vehicle) {
        if (!(vehicle instanceof BastionEntity)) return bounds;
        // This hull has no dedicated COLLISION part, so getCombinedAABB falls back
        // to the shorter entity box. Use the same hull bounds as the push solver.
        return VehicleMotionUtils.calculateCombinedAABBOptimized(vehicle).expandTowards(vehicle.getDeltaMovement());
    }

    @WrapOperation(method = "crushEntities", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;isInObb(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)Z", ordinal = 0))
    private static boolean helldivers$bastionHullContact(VehicleEntity vehicle, Entity target, Vec3 movement,
                                                       Operation<Boolean> original) {
        if (!(vehicle instanceof BastionEntity)) return original.call(vehicle, target, movement);

        // SBW stops its entire damage loop at the first receding target.
        // Reject those targets before they can hide a valid contact further down the list.
        Vec3 closingVelocity = movement.subtract(target.getDeltaMovement());
        if (closingVelocity.dot(vehicle.position().vectorTo(target.position())) <= 0) return false;
        return original.call(vehicle, target, movement) || original.call(vehicle, target, Vec3.ZERO);
    }

    @ModifyVariable(
            method = "resolveObbWorldCollision(Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;"
                    + "Lnet/minecraft/world/phys/Vec3;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private static List<OBB> helldivers$useFrvChassisAndWheels(List<OBB> boxes, VehicleEntity vehicle, Vec3 movement) {
        if (!(vehicle instanceof FrvEntity) || boxes.size() != 1) return boxes;

        OBB chassis = vehicle.getCollisionOBB();
        List<OBB> allBoxes = vehicle.getOBBs();
        if (chassis == null || allBoxes.isEmpty()) return boxes;

        OBB probe = boxes.get(0);
        if (probe == chassis) return allBoxes;

        // The step-up and step-down probes are translated copies of the chassis.
        // Apply the same translation to the wheels before running the shared solver.
        Vec3 offset = new Vec3(probe.center.x - chassis.center.x, probe.center.y - chassis.center.y,
                probe.center.z - chassis.center.z);
        List<OBB> moved = new ArrayList<>(allBoxes.size());
        for (OBB box : allBoxes) moved.add(box == chassis ? probe : box.move(offset));
        return moved;
    }
}
