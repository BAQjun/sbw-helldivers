package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.compat.TaczExplosionAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "com.tacz.guns.util.block.ProjectileExplosion", remap = false)
public abstract class TaczExplosionMixin implements TaczExplosionAccess {
    @Shadow @Final private float power;

    @Unique
    @Override public float helldivers$getBlastDamage() {
        return power;
    }
}
