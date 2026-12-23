package com.example.sbwhelldiver.compat;

import net.minecraft.world.phys.Vec3;

/** Implemented only on TACZ bullets; safe to reference without installing TACZ. */
public interface TaczBulletAccess {
    net.minecraft.resources.ResourceLocation helldivers$gunId();
    float helldivers$blastRadius();
    float helldivers$blastPower();
    void helldivers$setBlastCenter(Vec3 center);
    Vec3 helldivers$blastCenter();
    float helldivers$shieldDamage(Vec3 hit);
    void helldivers$detonateAtShield(Vec3 hit);
}
