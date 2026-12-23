package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.compat.TaczBulletAccess
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

/** EOF Helldivers gun pack. IDs come from the gun index, not ammo or held item.
 * Damage lives in the pack. AP and demolition are unscaled HD2 attack levels.
 */
internal object GunPack {
    @JvmStatic
    fun burn(id: net.minecraft.resources.ResourceLocation?, target: Entity, owner: Entity?): Boolean {
        if (id?.namespace != "zeta") return false
        when (id.path) {
            "r4", "ar2", "las_5", "las98" -> StrikeTargeting.parent(target)?.let {
                com.example.sbwhelldiver.effect.FlameDamage.ignite(it, owner)
            }
            else -> return false
        }
        return true
    }

    // Optional GunsmithLib stores both the direct-hit effects and cloud payload on the arrow.
    private val poisonSetters by lazy {
        runCatching {
            val api = Class.forName("mod.chloeprime.gunsmithlib.common.internal.EnhancedKineticBullet")
            api.getMethod("gunsmithlib\$setPotionCloudDuration", Integer.TYPE) to
                api.getMethod("gunsmithlib\$setPotionEffects", List::class.java)
        }.getOrNull()
    }

    const val TORCH_RANGE = 18.0
    fun replaceProjectile(projectile: net.minecraft.world.entity.projectile.Projectile,
                          owner: net.minecraft.world.entity.LivingEntity): Boolean {
        val bullet = projectile as? TaczBulletAccess ?: return false
        val id = bullet.`helldivers$gunId`() ?: return false
        if (id.namespace != "zeta") return false
        when (id.path) {
            "s11" -> if (bullet.`helldivers$blastRadius`() > 0f) {
                poisonSetters?.let { (cloud, effects) ->
                    if (cloud.declaringClass.isInstance(projectile)) {
                        cloud.invoke(projectile, 0)
                        effects.invoke(projectile, emptyList<Any>())
                    }
                }
            }
            "flam66" -> {
                val level = projectile.level() as? ServerLevel ?: return false
                val start = owner.eyePosition
                val direction = projectile.deltaMovement.takeIf { it.lengthSqr() > 1e-8 }?.normalize() ?: owner.lookAngle
                FlameJet.spray(level, owner, start, direction, TORCH_RANGE, bullet.`helldivers$shieldDamage`(start))
                com.example.sbwhelldiver.network.TorcherPacket.send(owner, direction)
                return true
            }
        }
        return false
    }

    private data class Profile(val direct: Int, val innerAp: Int = 0,
        val outerAp: Int = 0, val blast: Int = 0, val inner: Double = 0.0, val outer: Double = 0.0)

    private val profiles = mapOf(
        "helldiver2:ar23c_liberator" to Profile(2),
        "helldiver2:ar23p_liberator" to Profile(3),
        "helldiver2:ar23_liberator" to Profile(2),
        "helldiver2:jar5_dominator" to Profile(3),
        "helldiver2:p19_redeemer" to Profile(2),
        "helldiver2:p2_peacemaker" to Profile(2),
        "helldiver2:r36_eruptor" to Profile(4, 3, 2, 20, 4.0, 7.0),
        "helldiver2:r63cs_diligence" to Profile(3),
        "helldiver2:r63_diligence" to Profile(2),
        "helldiver2:sg225ie_breaker" to Profile(2),
        "helldiver2:sg225_breaker" to Profile(2),
        "helldiver2:smg37_defender" to Profile(2),
        "zeta:ac7" to Profile(4, 3, 2, 30, 2.0, 4.0),
        "zeta:apw1" to Profile(4),
        "zeta:ar2" to Profile(3),
        "zeta:ar21" to Profile(2),
        "zeta:ar32" to Profile(3),
        "zeta:ar59" to Profile(2),
        "zeta:ar61" to Profile(2),
        "zeta:arc12" to Profile(3),
        "zeta:arc3" to Profile(7),
        "zeta:br_14" to Profile(3),
        "zeta:cqc30" to Profile(3),
        "zeta:crossbow" to Profile(3, 3, 2, 20, 3.0, 6.0),
        "zeta:dbs2" to Profile(3),
        "zeta:eat411" to Profile(6, 6, 5, 40, 10.0, 25.0),
        "zeta:flam66" to Profile(4),
        "zeta:gl21" to Profile(1, 3, 2, 30, 3.5, 7.5),
        "zeta:gl28" to Profile(4, 4, 3, 30, 2.0, 4.0),
        "zeta:gp31" to Profile(3, 3, 2, 30, 2.25, 6.5),
        "zeta:gr8" to Profile(6, 3, 2, 30, 1.5, 3.0),
        "zeta:las12" to Profile(3),
        "zeta:las13" to Profile(2),
        "zeta:las58" to Profile(3),
        "zeta:las98" to Profile(4),
        "zeta:las_16" to Profile(2),
        "zeta:las_5" to Profile(2),
        "zeta:m1000" to Profile(3),
        "zeta:m105" to Profile(2),
        "zeta:m206" to Profile(4),
        "zeta:mgx42" to Profile(2),
        "zeta:mp98" to Profile(2),
        "zeta:p113" to Profile(3),
        "zeta:p35" to Profile(4),
        "zeta:p4" to Profile(4),
        "zeta:p92" to Profile(3),
        "zeta:plas101" to Profile(3, 3, 2, 10, 1.0, 2.0),
        "zeta:plas45" to Profile(4, 4, 3, 10, 2.3, 3.0),
        "zeta:plas_1" to Profile(2, 3, 2, 10, 1.0, 2.0),
        "zeta:quasar" to Profile(6, 3, 2, 30, 1.5, 3.0),
        "zeta:r2" to Profile(2),
        "zeta:r4" to Profile(3),
        "zeta:r6" to Profile(3),
        "zeta:r72" to Profile(2),
        "zeta:railgun" to Profile(5),
        "zeta:rl77" to Profile(3, 3, 2, 25, 3.0, 5.0),
        "zeta:s11" to Profile(5, 6, 5, 30, 2.0, 5.0),
        "zeta:sg20" to Profile(3),
        "zeta:sg225sp" to Profile(2),
        "zeta:sg451" to Profile(2),
        "zeta:sg8" to Profile(2),
        "zeta:sg8p" to Profile(2, 3, 2, 10, 2.3, 3.0),
        "zeta:sg8s" to Profile(3),
        "zeta:sg97" to Profile(3),
        "zeta:smg32" to Profile(3),
        "zeta:spear" to Profile(7, 3, 2, 30, 1.5, 3.0),
        "zeta:ultimatum" to Profile(6, 6, 5, 40, 2.0, 12.0),
        "zeta:vg70" to Profile(2),
    )

    private fun profile(source: Entity?): Profile? {
        val bullet = source as? TaczBulletAccess ?: return null
        val id = bullet.`helldivers$gunId`()?.toString() ?: return null
        val base = profiles[id] ?: return null
        val power = bullet.`helldivers$blastPower`()
        return when {
            id == "zeta:ar21" && power > 0 -> Profile(3, 3, 2, 30, 2.25, 6.5)
            id == "zeta:ac7" && power > 27 -> Profile(2, 3, 2, 20, 2.0, 7.0)
            id == "zeta:gr8" && power >= 120 -> Profile(5, 4, 3, 30, 3.0, 7.5)
            id == "zeta:plas45" && power >= 120 -> Profile(5, 5, 4, 30, 3.0, 4.0)
            id == "zeta:plas101" && power >= 45 -> Profile(3, 3, 2, 10, 2.9, 3.0)
            id == "zeta:rl77" && power >= 75 -> Profile(3, 3, 2, 20, 4.0, 6.0)
            else -> base
        }
    }

    fun penetration(source: DamageSource, victim: Entity): Int? {
        val p = profile(source.directEntity) ?: return null
        if (!CrewProtection.isBlast(source)) return p.direct
        if (p.innerAp == 0) return null
        val origin = (source.directEntity as? TaczBulletAccess)?.`helldivers$blastCenter`()
            ?: source.sourcePosition ?: return p.outerAp
        return if (SentryExplosion.distanceToBody(origin, victim.boundingBox) <= p.inner) p.innerAp else p.outerAp
    }

    fun matches(source: Entity) = profile(source) != null

    fun demolition(source: Entity) = profile(source)?.blast ?: 0

    fun blast(level: ServerLevel, source: Entity?, origin: Vec3) {
        val p = profile(source) ?: return
        // TaCZ posts Detonate before hurt, while the bullet can still be at the start of its tick.
        val bullet = source as? TaczBulletAccess ?: return
        if (bullet.`helldivers$blastCenter`() == null && bullet.`helldivers$gunId`()?.toString() == "zeta:s11") {
            val radius = bullet.`helldivers$blastRadius`().toDouble()
            if (radius > 0.0) {
                MortarFieldEntity.create(level, origin, MortarFieldEntity.Kind.GAS, radius.coerceAtMost(16.0),
                    lifetimeTicks = 200).gasAmplifier = if (radius > 5.0) 1 else 0
            }
        }
        bullet.`helldivers$setBlastCenter`(origin)
        if (p.blast >= 20) Demolition.blast(level, source, origin, p.inner, p.outer, p.blast)
    }
}
