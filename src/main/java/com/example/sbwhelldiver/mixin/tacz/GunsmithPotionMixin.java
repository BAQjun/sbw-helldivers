package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.compat.TaczBulletAccess;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppress the two consumers of GunsmithLib effects after attachments have been merged. */
@Pseudo
@Mixin(targets = "mod.chloeprime.gunsmithlib.common.gunpack_extension.shared.potion_effect.PotionEffectBehavior", remap = false)
public abstract class GunsmithPotionMixin {
    @Unique
    private static boolean helldivers$gasArrow(Entity entity) {
        return entity instanceof TaczBulletAccess arrow && arrow.helldivers$blastRadius() > 0
                && "zeta:s11".equals(String.valueOf(arrow.helldivers$gunId()));
    }

    @Inject(method = "onGunshotPost", at = @At("HEAD"), cancellable = true, require = 0)
    private static void helldivers$skipHit(EntityHurtByGunEvent.Post event, CallbackInfo ci) {
        if (helldivers$gasArrow(event.getBullet())) ci.cancel();
    }

    @Inject(method = "onBulletLeaveLevel", at = @At("HEAD"), cancellable = true, require = 0)
    private static void helldivers$skipCloud(EntityLeaveLevelEvent event, CallbackInfo ci) {
        if (helldivers$gasArrow(event.getEntity())) ci.cancel();
    }
}
