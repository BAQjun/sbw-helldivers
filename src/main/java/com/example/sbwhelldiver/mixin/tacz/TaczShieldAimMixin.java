package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerAim", remap = false)
public abstract class TaczShieldAimMixin {
    @Inject(method = "getClientAimingProgress", at = @At("HEAD"), cancellable = true)
    private void helldivers$shieldReplacesAim(float partial, CallbackInfoReturnable<Float> cir) {
        if (BallisticShieldVisual.blocksTaczAds()) cir.setReturnValue(0f);
    }
}
