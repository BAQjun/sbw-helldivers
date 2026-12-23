package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.TorcherVisual;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.item.GunItemRendererWrapper", remap = false)
public abstract class TorcherMuzzleMixin {
    @Inject(method = "cacheMuzzlePosition", at = @At("TAIL"), require = 0)
    private static void helldivers$firstPerson(CallbackInfo ci) {
        TorcherVisual.firstPerson(com.tacz.guns.client.renderer.item.GunItemRendererWrapper.muzzleRenderOffset);
    }
}
