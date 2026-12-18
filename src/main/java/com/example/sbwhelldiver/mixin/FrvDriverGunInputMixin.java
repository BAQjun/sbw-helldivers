package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.event.ClickEventHandler;
import com.example.sbwhelldiver.entity.FrvEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClickEventHandler.class, remap = false)
abstract class FrvDriverGunInputMixin {
    @Inject(method = {"handleWeaponFirePress", "handleWeaponZoomPress"}, at = @At("HEAD"), cancellable = true)
    private void helldivers$restrictHandheldInput(Player player, ItemStack stack, CallbackInfo ci) {
        if (!FrvEntity.blocksHeldItems(player)) return;

        // SBW handles the FRV machine gun through its mounted weapon input.
        if (FrvEntity.isOperatingMountedWeapon(player) && player.getVehicle() instanceof FrvEntity vehicle
            && vehicle.hasWeapon(vehicle.getSeatIndex(player)) && vehicle.banHand(player)) return;

        ci.cancel();
    }
}
