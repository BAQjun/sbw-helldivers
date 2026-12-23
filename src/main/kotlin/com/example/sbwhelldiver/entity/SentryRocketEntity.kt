package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.projectile.SmallRocketEntity
import com.atsuishio.superbwarfare.resource.model.ProjectileModelReloadListener
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

open class SentryRocketEntity(type: EntityType<out SmallRocketEntity>, level: Level) : SmallRocketEntity(type, level), StratagemProjectileBlast {
    internal var emitterId = -1

    // Exclude only the launch hull from swept direct hits, even after the operator dismounts.
    override fun getHitResult(entity: net.minecraft.world.entity.Entity, startVec: net.minecraft.world.phys.Vec3,
                              endVec: net.minecraft.world.phys.Vec3): com.atsuishio.superbwarfare.world.phys.EntityResult? {
        if (emitterId != -1 && entity.id == emitterId) return null
        return super.getHitResult(entity, startVec, endVec)
    }

    protected open val innerBlastRadius get() = com.example.sbwhelldiver.config.TurretConfigs.get("rocket_sentry").innerRadius!!.get()

    init {
        setDamage(80f)
        setExplosionDamage(20f)
        setExplosionRadius(4f)
        setHeadShot(1f)
        setLegShot(1f)
    }

    // SmallRocketEntity calls this after moving; authoritative segments below replace it.
    override fun smallTrail() {}

    override fun projectileMove(level: Level) {
        val from = position()
        super.projectileMove(level)
        if (!isRemoved) RocketTrails.send(this, from, position())
    }

    override fun onHit(result: net.minecraft.world.phys.HitResult) {
        RocketTrails.send(this, position(), result.location)
        super.onHit(result)
    }

    override fun afterHitBlock(result: net.minecraft.world.phys.BlockHitResult) {
        if (level().isClientSide) return
        // SBW also breaks the impact block independently of its explosion.
        if (com.example.sbwhelldiver.config.HelldiversConfig.stratagemExplosionBlockDamage.get()) {
            super.afterHitBlock(result)
        } else {
            causeExplode(result.location)
            discard()
        }
    }

    override fun explodeStratagem(vec3: Vec3) = SentryExplosion.explode(this, vec3,
        innerBlastRadius, hasExplosionDestroy())
    override fun getModelInstance() = ProjectileModelReloadListener.getModel(MODEL)?.createInstance()

    companion object {
        val MODEL = ResourceLocation.fromNamespaceAndPath("superbwarfare", "models/bedrock/projectile/small_rocket.geo.json")
    }
}
