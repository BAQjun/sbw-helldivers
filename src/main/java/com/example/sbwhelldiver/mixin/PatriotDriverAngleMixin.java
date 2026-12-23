package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleVecUtils;
import com.example.sbwhelldiver.entity.PatriotEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = VehicleVecUtils.class, remap = false)
abstract class PatriotDriverAngleMixin {
    // SBW aligns the player before startRiding asks canAddPassenger.
    @Inject(method = "setDriverAngle", at = @At("HEAD"), cancellable = true, remap = false)
    private static void helldivers$checkRearHatch(VehicleEntity vehicle, Player player, CallbackInfo ci) {
        if (vehicle instanceof PatriotEntity suit && player.getVehicle() != suit && !suit.isAtRearHatch(player)) {
            ci.cancel();
        }
    }
}
