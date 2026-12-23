package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.MOD_ID
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import java.util.WeakHashMap
import net.minecraftforge.fml.ModList

internal object ArmorRules {
    private const val BUGS = "termicraft"
    private val enabled by lazy { ModList.get().isLoaded(BUGS) }
    private fun Entity.key() = BuiltInRegistries.ENTITY_TYPE.getKey(type)
    private fun Entity?.bugId() = this?.key()?.takeIf { it.namespace == BUGS }?.path
    // Direct impact, inner explosion and outer explosion use separate penetration.
    // For weapons without published blast bands the nearest ammunition family is used.
    private data class Weapon(val direct: Int, val inner: Int, val outer: Int)

    private val weapons = buildMap {
        fun ap(d: Int, i: Int, o: Int, vararg ids: String) {
            val weapon = Weapon(d, i, o)
            for (id in ids) put(id, weapon)
        }
        ap(3,3,3,"machine_gun_sentry","gatling_sentry","guard_dog","sentry_bullet","frv_supply")
        ap(4,4,4,"hmg_emplacement","frv","frv_flamer","flame_sentry","laser_sentry","tesla_tower")
        ap(4,3,2,"pelican_cannon_round")
        ap(5,3,2,"emancipator_shell")
        ap(5,3,2,"sentry_cannon_shell","sentry_rocket","orbital_gatling_round","eagle_cannon_round")
        ap(6,3,2,"patriot_rocket")
        ap(6,5,4,"anti_tank_emplacement_shell")
        ap(8,5,4,"bastion_shell")
        ap(0,3,2,"grenadier_grenade","mortar_shell","gas_mortar_shell","ems_mortar_shell")
        ap(0,3,2,"anti_personnel_mine","incendiary_mine","gas_mine","eagle_cluster_bomblet")
        ap(0,5,4,"anti_tank_mine","c4_charge")
        // Solo Silo's two pulses are represented by a single dual-radius blast here.
        ap(0,9,7,"solo_silo_missile")
        ap(7,5,4,"eagle_bomb","eagle_110mm_rocket","orbital_120mm_shell","orbital_field_shell")
        ap(7,3,2,"eagle_cluster_bomb","eagle_napalm_airstrike_bomb","eagle_gas_strike_bomb",
            "eagle_smoke_strike_bomb","orbital_airburst_shell")
        ap(3,3,2,"orbital_airburst_bomblet")
        ap(5,3,2,"orbital_napalm_shell")
        ap(8,6,5,"orbital_precision_shell")
        ap(7,6,5,"orbital_railcannon_shell","eagle_500kg_bomb")
        ap(10,10,10,"hellbomb","armed_hellbomb_backpack")
        ap(6,6,6,"orbital_laser")
    }

    // The outer band is scoped to the exact damage call, including nested explosions.
    private val outerBlast = ThreadLocal<DamageSource>()
    fun <T> blast(source: DamageSource, outer: Boolean, action: () -> T): T {
        if (!outer) return action()
        val previous = outerBlast.get()
        outerBlast.set(source)
        return try { action() } finally {
            if (previous == null) outerBlast.remove() else outerBlast.set(previous)
        }
    }

    private fun penetration(s: DamageSource, victim: Entity): Int? {
        val direct = s.directEntity
        GunPack.penetration(s, victim)?.let { return it }
        val type = s.typeHolder().unwrapKey().orElse(null)?.location()
        if (type?.namespace == MOD_ID) when (type.path) {
            "hellpod_impact" -> return 10
            "laser_beam" -> return when (direct) {
                is OrbitalLaserEntity -> 6
                is SentryHellpodEntity -> 4
                else -> 2
            }
            "flame_jet" -> return 4
            "tesla_arc" -> return if (direct is SentryHellpodEntity) 4 else 7
            "gas" -> return 6
            "heavy_burning", "sentry_burning" -> return 4
            "giant_explosion" -> if (direct == null) return 10
        }
        if (direct is SentryBulletEntity) {
            val gun = direct.level().getEntity(direct.emitterId)
            return when (gun) {
                is BastionEntity, is HmgEmplacementEntity -> 4
                is FrvEntity -> if (gun.isSupply) 3 else 4
                else -> 3
            }
        }
        if (direct is SiloMissileEntity && direct.stormRound) return if (outerBlast.get() === s) 4 else 5
        val key = direct?.key()
        if (direct is BastionEntity && !CrewProtection.isBlast(s)) return 7
        if (direct is FrvEntity && !CrewProtection.isBlast(s)) return 4
        if (key?.namespace == MOD_ID) {
            if (CrewProtection.isBlast(s)) {
                if (direct is PatriotEntity) return if (outerBlast.get() === s) 2 else 3
                if (direct is FrvEntity || direct is BastionEntity) return 6
            }
            val w = weapons[key.path]
            if (w != null) return when {
                outerBlast.get() === s -> w.outer
                CrewProtection.isBlast(s) -> w.inner
                else -> w.direct
            }
        }
        if (direct === s.entity && direct?.vehicle is PatriotEntity && type?.path == "player_attack") return 4
        val owner = s.entity?.key()
        return if (owner?.namespace == MOD_ID) weapons[owner.path]?.direct else null
    }

    // Termicraft sets these flags for the duration of parent.hurt and restores them in finally.
    // Cache the lookup per concrete class. Unknown versions retain the main body's armor.
    private val weakPoint = object : ClassValue<java.lang.reflect.Field?>() {
        override fun computeValue(type: Class<*>): java.lang.reflect.Field? {
            var current: Class<*>? = type
            while (current != null && current.name.startsWith("com.termicraft.")) {
                current.declaredFields.firstOrNull { it.type == Boolean::class.javaPrimitiveType &&
                    (it.name == "unarmoredPartHit" || it.name == "incomingSpewerTailHit") &&
                    it.trySetAccessible() }?.let { return it }
                current = current.superclass
            }
            return null
        }
    }

    private fun scale(ap: Int, armor: Int) = when {
        ap < armor -> 0f
        ap == armor -> .65f
        else -> 1f
    }

    fun againstBug(target: Entity, s: DamageSource): Float? {
        if (!enabled) return null
        val armor = when (target.bugId()) {
            "scavager","pouncer","bile_spitter","hunter" -> 0
            "warrior","alpha_warrior","stalker" -> 1
            "hive_guard","alpha_commander","nursing_spewer","bile_spewer" -> 2
            "charger","acid_charger","behemoth_charger","bile_titan","dragonroach" -> 4
            else -> return null
        }
        val ap = penetration(s, target) ?: return null
        val weak = armor >= 2 && weakPoint.get(target.javaClass)?.getBoolean(target) == true
        return scale(ap, if (weak) 0 else armor)
    }

    fun fromBug(s: DamageSource) = enabled && (s.entity.bugId() != null || s.directEntity.bugId() != null ||
        s.typeHolder().unwrapKey().orElse(null)?.location()?.namespace == BUGS)

    private data class Hit(val attacker: Int?, val direct: Int?, val kind: String)
    private class Batch(val tick: Long, val hits: MutableSet<Hit> = HashSet())
    private val batches = WeakHashMap<Entity, Batch>()

    fun vehicle(v: Entity, s: DamageSource, armor: Int, amount: Float): Float {
        if (v.level().isClientSide) return amount
        if (!fromBug(s)) return penetration(s, v)?.let { amount * scale(it, armor) } ?: amount
        // One cone / stomp can enumerate the vehicle and every passenger on the same tick.
        val tick = v.level().gameTime
        val batch = batches[v]?.takeIf { it.tick == tick } ?: Batch(tick).also { batches[v] = it }
        if (!batch.hits.add(Hit(s.entity?.id, s.directEntity?.id, s.msgId))) return 0f
        val acid = s.typeHolder().unwrapKey().orElse(null)?.location()?.path?.contains("acid") == true
        val ap = when (s.directEntity.bugId() ?: s.entity.bugId()) {
            "scavager","pouncer" -> 2
            "hunter" -> 3
            "charger","acid_charger","behemoth_charger","bile_titan" -> if (acid) 5 else 7
            "nursing_spewer","bile_spewer" -> if (acid) 5 else 4
            "bile_spewer_mortar" -> 8
            "bile_spitter","bile_spitter_glob" -> 4
            else -> 4
        }
        return amount * scale(ap, armor)
    }
}
