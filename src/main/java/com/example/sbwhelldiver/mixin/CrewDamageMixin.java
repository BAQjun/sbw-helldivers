package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.example.sbwhelldiver.entity.BastionEntity;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.example.sbwhelldiver.entity.PatriotEntity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = VehicleEntity.class, remap = false)
abstract class CrewDamageMixin {
    // Only change the two self-hit checks. Keep damage attribution, armor and team checks for other attackers.
    @ModifyExpressionValue(method = {"hurt", "m_6469_"}, at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/tools/DamageTypeTool;isGunDamage(Lnet/minecraft/world/damagesource/DamageSource;)Z"))
    private boolean helldivers$driverGun(boolean gun, DamageSource source, float amount) {
        VehicleEntity vehicle = (VehicleEntity)(Object)this;
        return gun && !(helldivers$crewVehicle(vehicle) && source.getEntity() != null
                && source.getEntity() == vehicle.getNthEntity(0));
    }

    @ModifyExpressionValue(method = {"hurt", "m_6469_"}, at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;getLastDriver()Lnet/minecraft/world/entity/Entity;"))
    private Entity helldivers$selfDamage(Entity driver, DamageSource source, float amount) {
        return driver == source.getEntity() && helldivers$crewVehicle(this) ? null : driver;
    }

    private static boolean helldivers$crewVehicle(Object vehicle) {
        return vehicle instanceof FrvEntity || vehicle instanceof BastionEntity || vehicle instanceof PatriotEntity;
    }
}
