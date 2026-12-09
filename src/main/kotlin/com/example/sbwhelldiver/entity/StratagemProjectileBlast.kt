package com.example.sbwhelldiver.entity

import net.minecraft.world.phys.Vec3

/** Projectiles with a Helldivers blast override called by either SBW impact API. */
interface StratagemProjectileBlast {
    fun explodeStratagem(at: Vec3)
}
