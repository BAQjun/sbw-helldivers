package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile;
import com.example.sbwhelldiver.entity.StratagemProjectileBlast;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FastThrowableProjectile.class, remap = false)
abstract class StratagemProjectileBlastMixin {
    @Group(name = "stratagemBlast", min = 1)
    @Inject(method = "causeExplode(Lnet/minecraft/world/phys/Vec3;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void helldivers$onImpact(Vec3 location, CallbackInfo callback) {
        if (this instanceof StratagemProjectileBlast blast) {
            blast.explodeStratagem(location);
            callback.cancel();
        }
    }

    @Group(name = "stratagemBlast", min = 1)
    @Inject(method = "causeExplode(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void helldivers$onImpactWithNormal(Vec3 location, Vec3 normal, CallbackInfo callback) {
        helldivers$onImpact(location, callback);
    }
}
