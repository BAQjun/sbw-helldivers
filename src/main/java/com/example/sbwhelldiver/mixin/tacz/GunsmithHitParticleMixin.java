package com.example.sbwhelldiver.mixin.tacz;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server gas field supplies its own particles in place of the pack's tox_mist. */
@Pseudo
@Mixin(targets = "mod.chloeprime.gunsmithlib.common.gunpack_extension.shared.hit_particle.HitParticleSystem", remap = false)
public abstract class GunsmithHitParticleMixin {
    @Inject(method = "onAmmoHitAnything(Lnet/minecraft/world/entity/projectile/Projectile;Lnet/minecraft/world/phys/HitResult;Lnet/minecraft/resources/ResourceLocation;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void helldivers$gas(Projectile bullet, HitResult hit, ResourceLocation id, CallbackInfo ci) {
        if (bullet instanceof com.example.sbwhelldiver.compat.TaczBulletAccess access
                && access.helldivers$blastRadius() > 0 && "zeta:s11".equals(String.valueOf(access.helldivers$gunId()))) {
            ci.cancel();
        }
    }
}
