package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3

class PelicanCannonRoundEntity(type: EntityType<out SmallCannonShellEntity>, level: Level) :
    SentryCannonShellEntity(type, level) {
    override val innerBlastRadius get() = 2.0

    init {
        // Original 40 mm APHE direct and explosive damage, scaled for the delivery aircraft.
        setDamage(450f * .16f)
        setExplosionDamage(150f * .16f)
        setExplosionRadius(6f)
        setCustomGravity(9.81f / (20f * 20f))
        setExplosionDestroy(false)
    }

    override fun tick() {
        val world = level()
        if (world is ServerLevel && !isLoadedCannonPath(world, position(), position().add(deltaMovement))) {
            discard()
            return
        }
        super.tick()
    }

    override fun explodeStratagem(vec3: Vec3) =
        SentryExplosion.explode(this, vec3, innerBlastRadius, false, genericEffects = false)

    override fun afterHitEntity(result: EntityHitResult) {
        explodeStratagem(result.location)
        discard()
    }
}
