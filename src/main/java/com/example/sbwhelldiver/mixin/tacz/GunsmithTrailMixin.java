package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.TorcherVisual;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "mod.chloeprime.gunsmithlib.client.gunpack_extension.BulletTrailSystem", remap = false)
public abstract class GunsmithTrailMixin {
    @Inject(method = "onBulletCreate", at = @At("HEAD"), cancellable = true, require = 0)
    private static void helldivers$trail(@org.spongepowered.asm.mixin.injection.Coerce net.neoforged.neoforge.event.entity.EntityEvent event, CallbackInfo ci) {
        if (event.getEntity() instanceof com.example.sbwhelldiver.compat.TaczBulletAccess bullet
                && bullet.helldivers$blastRadius() > 0 && "zeta:s11".equals(String.valueOf(bullet.helldivers$gunId()))) {
            ci.cancel();
        }
    }
}
