package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.TaczDirectionalShield;
import com.tacz.guns.client.gameplay.LocalPlayerDataHolder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerReload", remap = false)
public abstract class TaczReloadAnimationMixin {
    @Shadow @Final private LocalPlayerDataHolder data;

    @Inject(method = "doReload", at = @At("HEAD"))
    private void helldivers$trackLocalReload(CallbackInfo ci) {
        TaczDirectionalShield.startReloadAnimation(data);
    }
}
