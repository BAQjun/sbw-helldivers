package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile
import com.atsuishio.superbwarfare.init.ModDamageTypes
import com.atsuishio.superbwarfare.init.ModSounds
import com.atsuishio.superbwarfare.network.message.receive.ClientIndicatorMessage
import com.atsuishio.superbwarfare.tools.CustomExplosion
import com.atsuishio.superbwarfare.tools.ParticleTool
import com.atsuishio.superbwarfare.tools.SoundTool
import com.atsuishio.superbwarfare.tools.sendPacket
import com.atsuishio.superbwarfare.tools.forceHurt
import com.example.sbwhelldiver.config.HelldiversConfig
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.network.HellbombBlastPacket
import com.example.sbwhelldiver.network.HellbombBlastPacket.Variant
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/** The inner sphere is full damage; immediately outside it starts at full damage minus one. */
object SentryExplosion {
    fun damageAt(distance: Double, damage: Float, inner: Double, outer: Double): Float {
        require(inner >= 0 && outer >= inner && outer > 0)
        if (distance > outer || damage <= 0) return 0f
        // Body coordinates can put an exact boundary a few ULPs outside the sphere.
        if (distance <= inner + 1e-7) return damage
        return ((damage - 1f).coerceAtLeast(0f) * (outer - distance) / (outer - inner)).toFloat()
    }

    // Measure from the blast to the closest point of the body, so a direct hit is in the inner sphere.
    fun distanceToBody(origin: Vec3, box: AABB): Double {
        val dx = origin.x - origin.x.coerceIn(box.minX, box.maxX)
        val dy = origin.y - origin.y.coerceIn(box.minY, box.maxY)
        val dz = origin.z - origin.z.coerceIn(box.minZ, box.maxZ)
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun explode(projectile: FastThrowableProjectile, origin: Vec3, inner: Double, destroyBlocks: Boolean, genericEffects: Boolean = true, particleType: com.atsuishio.superbwarfare.tools.ParticleTool.ParticleType? = null) {
        val level = projectile.level() as? ServerLevel ?: return
        if (projectile.exploded) return
        projectile.exploded = true
        val outer = projectile.getExplosionRadius().toDouble()
        val blastClass = (projectile as? SentryCannonShellEntity)?.blastClass ?: BlastClass.STANDARD
        val source = ModDamageTypes.causeProjectileExplosionDamage(level.registryAccess(), projectile, projectile.owner)
        applyDamage(level, projectile, projectile.owner, source, origin, projectile.getExplosionDamage(), inner, outer, blastClass)
        if (!genericEffects) {
            // Native EMS impact audio replaces the generic explosion packet and its sound.
            level.sendParticles(ParticleTypes.EXPLOSION, origin.x, origin.y, origin.z, 1, 0.0, 0.0, 0.0, 0.0)
            return
        }
        // Keep SBW's sound, shake and terrain pass. StratagemBlockDamageMixin supplies blast
        // power to the terrain pass while the damage above handles entities once.
        val effects = CustomExplosion.Builder(projectile).attacker(projectile.owner).damage(0f)
            .radius(projectile.getExplosionRadius()).position(origin).destroyBlock(destroyBlocks && HelldiversConfig.stratagemExplosionBlockDamage.get())
        particleType?.let { effects.withParticleType(it) }
        val visual = when {
            projectile is Eagle500kgBombEntity -> Variant.EAGLE_500KG
            outer <= 0.0 || projectile.getExplosionDamage() <= 0f -> null
            projectile is EagleNapalmBombEntity -> Variant.NAPALM_IMPACT
            (projectile.type === ModEntities.SENTRY_CANNON_SHELL.get() || projectile is EmancipatorShellEntity) ||
                projectile is SentryRocketEntity || projectile is Eagle110mmRocketEntity -> Variant.CANNON_IMPACT
            projectile.type === ModEntities.MORTAR_SHELL.get() -> Variant.MORTAR_IMPACT
            projectile is EagleBombEntity || projectile is Orbital120ShellEntity -> Variant.BOMB_IMPACT
            else -> null
        }
        if (visual == null) {
            effects.explode()
        } else {
            sendBlastVisual(level, projectile, origin, visual)
            HellbombAudio.withCustomBlast(level, origin, replaceSound = false) { effects.explode() }
        }
    }

    fun soloSilo(level: ServerLevel, missile: SiloMissileEntity, owner: ServerPlayer?, origin: Vec3) {
        val radius = if (missile.stormRound) 5f else 6f
        val damage = if (missile.stormRound) 320f else 400f
        applyDamage(level, missile, owner, level.damageSources().explosion(missile, owner), origin, damage, 3.0, radius.toDouble(), BlastClass.STANDARD, confirmHit = true)
        sendBlastVisual(level, missile, origin, Variant.SOLO_SILO)
        SoloSiloAudio.impact(level, origin)
        HellbombAudio.withCustomBlast(level, origin) {
            CustomExplosion.Builder(missile).attacker(owner).damage(0f).radius(radius).position(origin)
                .destroyBlock(HelldiversConfig.stratagemExplosionBlockDamage.get()).explode()
        }
    }

    enum class BlastClass { STANDARD, GIANT_INNER, GIANT }

    const val C4_DAMAGE = 320f
    const val HELLBOMB_DAMAGE = 1600f

    private val GIANT_EXPLOSION = ResourceKey.create(Registries.DAMAGE_TYPE,
        ResourceLocation.fromNamespaceAndPath(com.example.sbwhelldiver.MOD_ID, "giant_explosion"))

    fun bypassesShields(source: DamageSource) = source.`is`(GIANT_EXPLOSION)

    private fun giantSource(level: ServerLevel, direct: Entity?, attacker: Entity?) =
        DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(GIANT_EXPLOSION), direct, attacker)

    fun c4(level: ServerLevel, charge: C4ChargeEntity, owner: ServerPlayer?, origin: Vec3) {
        val source = level.damageSources().explosion(charge, owner)
        val hit = applyDamage(level, charge, owner, source, origin, C4_DAMAGE, 3.0, 7.0, BlastClass.STANDARD,
            confirmHit = owner != null, knockbackScale = .2)
        if (owner != null && hit) {
            SoundTool.playLocalSound(owner, ModSounds.INDICATION.get())
            owner.sendPacket(ClientIndicatorMessage(0, 5))
        }
        C4Audio.play(level, origin, C4Audio.Cue.BLAST)
        sendBlastVisual(level, charge, origin, Variant.C4)
        HellbombAudio.withCustomBlast(level, origin) {
            CustomExplosion.Builder(charge).attacker(owner).damage(0f).radius(7f).position(origin)
                .destroyBlock(HelldiversConfig.stratagemExplosionBlockDamage.get()).explode()
        }
    }

    fun frvTank(level: ServerLevel, vehicle: FrvEntity, fuel: Int) {
        val owner = vehicle.lastAttacker
        if (fuel <= 0) {
            CustomExplosion.Builder(vehicle).attacker(owner).damage(20f).radius(3f).explode()
            return
        }
        val origin = vehicle.boundingBox.center
        val giant = fuel >= FrvEntity.FUEL_CAPACITY / 2
        // ExplosionSettings 277/278 share damage 453. Row 278 lacks the giant flag.
        val outer = if (giant) 25.0 else 20.0
        val inner = if (giant) 10.0 else 6.7
        applyDamage(level, vehicle, owner, level.damageSources().explosion(vehicle, owner), origin,
            240f, inner, outer, if (giant) BlastClass.GIANT_INNER else BlastClass.STANDARD)
        sendBlastVisual(level, vehicle, origin, Variant.EAGLE_500KG)
        HellbombAudio.withCustomBlast(level, origin, replaceSound = false) {
            CustomExplosion.Builder(vehicle).attacker(owner).damage(0f).radius(outer.toFloat())
                .position(origin).withParticleType(ParticleTool.ParticleType.HUGE)
                .destroyBlock(HelldiversConfig.stratagemExplosionBlockDamage.get()).explode()
        }
    }

    // Only a worn pack supplies a cabin. A thrown pack keeps its owner but never inherits their vehicle.
    internal class CabinBlast(level: ServerLevel, bomb: Entity) : DamageSource(
        level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(GIANT_EXPLOSION), bomb, null)

    fun hellbomb(level: ServerLevel, bomb: Entity, owner: Entity?, origin: Vec3, cabin: Entity? = null) {
        val outer = 25.0
        val variant = if (bomb is ArmedHellbombBackpackEntity) Variant.PORTABLE_HELLBOMB
                      else Variant.FIXED_HELLBOMB
        sendBlastVisual(level, bomb, origin, variant)
        applyDamage(level, bomb, owner, giantSource(level, bomb, owner), origin, HELLBOMB_DAMAGE, 17.0, outer, BlastClass.GIANT,
            cabin = cabin?.takeIf { it is FrvEntity || it is BastionEntity || it is PatriotEntity })
        HellbombAudio.withCustomBlast(level, origin) {
            CustomExplosion.Builder(bomb).attacker(owner).damage(0f)
                .radius(outer.toFloat()).position(origin).withParticleType(ParticleTool.ParticleType.HUGE)
                .destroyBlock(HelldiversConfig.stratagemExplosionBlockDamage.get()).explode()
        }
    }

    private fun sendBlastVisual(level: ServerLevel, source: Entity, origin: Vec3, variant: Variant) {
        val start = origin.add(0.0, .05, 0.0)
        val groundHit = level.clip(ClipContext(start, origin.add(0.0, -16.0, 0.0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source))
        val groundY = if (groundHit.type == HitResult.Type.BLOCK) groundHit.location.y else Double.NEGATIVE_INFINITY
        HellbombBlastPacket(origin, groundY, variant).send(level)
    }

    private fun applyDamage(level: ServerLevel, direct: Entity?, owner: Entity?, source: DamageSource, origin: Vec3,
                            damage: Float, inner: Double, outer: Double, blastClass: BlastClass,
                            confirmHit: Boolean = false, knockbackScale: Double = 1.0, cabin: Entity? = null): Boolean {
        var hit = false
        val fullDamageRadius = inner.coerceIn(0.0, outer.coerceAtLeast(0.0))
        if (direct != null && damage > 0) Demolition.blast(level, direct, origin, fullDamageRadius, outer)
        if (outer > 0 && damage > 0) {
            val blast=net.minecraft.world.level.Explosion(level,direct,origin.x,origin.y,origin.z,outer.toFloat(),false,net.minecraft.world.level.Explosion.BlockInteraction.KEEP)
            // Snapshot before any death or ejection. Resolve internal damage exactly once,
            // without attributing it to a teammate on servers with friendly fire disabled.
            val inside = if (cabin == null) emptyList() else cabin.passengers + cabin
            val targets = level.getEntities(direct, AABB(origin, origin).inflate(outer)) { it !in inside && !it.isRemoved && !it.ignoreExplosion(blast) }
            val bypassRadius = when (blastClass) {
                BlastClass.GIANT -> outer
                BlastClass.GIANT_INNER -> fullDamageRadius
                BlastClass.STANDARD -> -1.0
            }
            val (unshielded, shielded) = targets.partition { distanceToBody(origin, it.boundingBox) <= bypassRadius }
            val covered = shielded.toMutableList()
            if (covered.isNotEmpty()) ShieldInterception.excludeCoveredBlastTargets(level, origin, covered) { distance ->
                damageAt(distance, damage, fullDamageRadius, outer)
            }
            val piercingSource = if (blastClass == BlastClass.GIANT_INNER && unshielded.isNotEmpty()) {
                giantSource(level, direct, owner)
            } else source
            fun damageTargets(group: List<Entity>, damageSource: DamageSource) {
                group.forEach { target ->
                    if (target.isRemoved) return@forEach
                    val distance = distanceToBody(origin, target.boundingBox)
                    val amount = damageAt(distance, damage, fullDamageRadius, outer)
                    if (amount <= 0f) return@forEach
                    // Each blast and the preceding direct hit must settle independently, as SBW projectiles do.
                    val cooldown = target.invulnerableTime
                    val countsAsHit = confirmHit && !hit && target !== owner && target.isPickable
                    val livingTarget = if (countsAsHit) target as? LivingEntity else null
                    val healthBefore = livingTarget?.health ?: 0f
                    val absorptionBefore = livingTarget?.absorptionAmount ?: 0f
                    val damaged = try {
                        target.invulnerableTime = 0
                        ArmorRules.blast(damageSource, distance > fullDamageRadius) {
                            target.forceHurt(damageSource, amount)
                        }
                    } finally {
                        target.invulnerableTime = cooldown
                    }
                    if (countsAsHit && damaged && (livingTarget == null ||
                            livingTarget.health < healthBefore || livingTarget.absorptionAmount < absorptionBefore)) {
                        hit = true
                    }
                    if (damaged && target is LivingEntity) {
                        val force = (amount * .015) * (1.0-target.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE))
                        val impulse = origin.vectorTo(target.boundingBox.center).normalize().scale(force * knockbackScale)
                        target.push(impulse.x, impulse.y, impulse.z)
                    }
                }
            }
            if (inside.isNotEmpty() && direct != null) damageTargets(inside, CabinBlast(level, direct))
            damageTargets(unshielded, piercingSource)
            damageTargets(covered, source)
        }
        return hit
    }
}
