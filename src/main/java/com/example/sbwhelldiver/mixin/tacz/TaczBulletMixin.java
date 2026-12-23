package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.compat.TaczBulletAccess;
import com.example.sbwhelldiver.compat.TaczHits;
import com.tacz.guns.util.TacHitResult;
import com.tacz.guns.util.ExplodeUtil;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczBulletMixin implements TaczBulletAccess {
    @Shadow private boolean explosion;
    @Shadow private boolean igniteEntity;
    @Unique private boolean helldivers$burningRound;

    @Unique
    @Override public float helldivers$blastRadius() { return explosion ? explosionRadius : 0f; }

    // After TaCZ's cancellable hit event. Remember ignition for subsequent pierced entities.
    @Inject(method = "onHitEntity", at = @At(value = "FIELD",
            target = "Lcom/tacz/guns/entity/EntityKineticBullet;igniteEntity:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD), require = 0)
    private void helldivers$burn(TacHitResult hit, Vec3 from, Vec3 to, CallbackInfo ci) {
        if (!igniteEntity && !helldivers$burningRound) return;
        Projectile bullet = (Projectile) (Object) this;
        if (bullet.level().isClientSide() || !com.tacz.guns.config.common.AmmoConfig.IGNITE_ENTITY.get()) return;
        if (com.example.sbwhelldiver.entity.GunPack.burn(getGunId(), hit.getEntity(), bullet.getOwner())) {
            igniteEntity = false;
            helldivers$burningRound = true;
        }
    }

    @Shadow public abstract net.minecraft.resources.ResourceLocation getGunId();

    @Unique
    @Override public net.minecraft.resources.ResourceLocation helldivers$gunId() { return getGunId(); }

    @Unique
    @Override public float helldivers$blastPower() { return explosion ? explosionDamage : 0f; }

    @Unique private Vec3 helldivers$center;
    @Unique
    @Override public void helldivers$setBlastCenter(Vec3 center) { helldivers$center = center; }
    @Unique
    @Override public Vec3 helldivers$blastCenter() { return helldivers$center; }

    @Shadow private float explosionDamage;
    @Shadow private float explosionRadius;
    @Shadow private boolean explosionKnockback;
    @Shadow private boolean explosionDestroyBlock;
    @Shadow private int pierce;
    @Shadow public abstract float getDamage(Vec3 hit);

    @Unique
    @Override public float helldivers$shieldDamage(Vec3 hit) {
        float damage = getDamage(hit);
        return Float.isFinite(damage) ? Math.max(0f, damage) : 0f;
    }

    @Unique
    @Override public void helldivers$detonateAtShield(Vec3 hit) {
        if (!explosion) return;
        Projectile bullet = (Projectile) (Object) this;
        ExplodeUtil.createExplosion(bullet.getOwner(), bullet, explosionDamage, explosionRadius,
                explosionKnockback, explosionDestroyBlock, hit);
    }

    @Inject(method = "onHitEntity", at = @At("HEAD"), cancellable = true)
    private void helldivers$hit(TacHitResult hit, Vec3 from, Vec3 to, CallbackInfo ci) {
        Projectile bullet = (Projectile) (Object) this;
        if (bullet.level().isClientSide()) return;
        if (TaczHits.absorb(bullet, hit)) {
            // The caller decrements pierce and discards before processing later hits.
            // The shield already handled the impact and any explosive payload.
            pierce = 1;
            ci.cancel();
        } else if (TaczHits.isStructure(hit.getEntity())) {
            // These are solid metal cover, not flesh that an AP round can traverse.
            // Native TACZ damage, AP split, ignition and explosion handling still run.
            pierce = 1;
        }
    }
}
