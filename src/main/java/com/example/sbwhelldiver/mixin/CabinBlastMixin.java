package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.event.LivingEventHandler;
import com.example.sbwhelldiver.entity.SentryExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LivingEventHandler.class, remap = false)
abstract class CabinBlastMixin {
    // Internal detonations already include the hull once. Do not redirect each seat's damage to it.
    @Inject(method = "onEntityAttacked", at = @At("HEAD"), cancellable = true)
    private void helldivers$insideArmor(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event, CallbackInfo ci) {
        if (event.getSource() instanceof SentryExplosion.CabinBlast) ci.cancel();
    }

    @Inject(method = "handleVehicleHurt", at = @At("HEAD"), cancellable = true)
    private void helldivers$skipSeatAbsorption(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event, CallbackInfo ci) {
        if (event.getSource() instanceof SentryExplosion.CabinBlast) ci.cancel();
    }
}
