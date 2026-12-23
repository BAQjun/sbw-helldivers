package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.ShieldPackCharge
import com.example.sbwhelldiver.item.DirectionalShield
import com.example.sbwhelldiver.item.BallisticShield
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageTypes
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityAttachment
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.monster.warden.Warden
import com.example.sbwhelldiver.compat.TaczBulletAccess
import com.example.sbwhelldiver.compat.TaczExplosionAccess
import com.atsuishio.superbwarfare.entity.projectile.IBulletProperties
import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile
import com.atsuishio.superbwarfare.tools.CustomExplosion
import com.example.sbwhelldiver.mixin.ProjectileImpactAccess
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.entity.projectile.windcharge.AbstractWindCharge
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import net.neoforged.neoforge.event.level.ExplosionEvent
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.projectile.*
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.common.Mod
import kotlin.math.*

/** Sweeps actual projectile motion before its entity tick: fast bullets cannot tunnel through the shell. */
@EventBusSubscriber(modid=MOD_ID)
object ShieldInterception {
    // Track loaded generators instead of scanning every mob/item in every world
    // twenty times per second, including worlds with no shields at all.
    private val loaded=java.util.IdentityHashMap<ServerLevel,MutableSet<ShieldGeneratorEntity>>()
    private val projectiles = java.util.IdentityHashMap<ServerLevel, MutableSet<Projectile>>()

    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    fun joined(event:net.neoforged.neoforge.event.entity.EntityJoinLevelEvent){
        val level = event.level as? ServerLevel ?: return
        when (val entity = event.entity) {
            is ShieldGeneratorEntity -> loaded.getOrPut(level) { linkedSetOf() }.add(entity)
            is Projectile -> if (entity !is TaczBulletAccess) projectiles.getOrPut(level) { linkedSetOf() }.add(entity)
        }
    }

    @SubscribeEvent fun left(event:net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent) {
        val level = event.level as? ServerLevel ?: return
        when (val entity = event.entity) {
            is ShieldGeneratorEntity -> loaded[level]?.remove(entity)
            is Projectile -> projectiles[level]?.remove(entity)
        }
    }

    @SubscribeEvent fun unload(event:net.neoforged.neoforge.event.level.LevelEvent.Unload) {
        val level = event.level as? ServerLevel ?: return
        loaded.remove(level)
        projectiles.remove(level)
    }

    @SubscribeEvent fun stopped(event:net.neoforged.neoforge.event.server.ServerStoppedEvent) {
        loaded.clear()
        projectiles.clear()
    }

    fun entry(from:Vec3,to:Vec3,center:Vec3,radius:Double=ShieldGeneratorEntity.RADIUS):Double? {
        val p=from.subtract(center);val v=to.subtract(from);val c=p.lengthSqr()-radius*radius
        if(c< -1e-7)return null // Outbound fire is never intercepted.
        val a=v.lengthSqr();if(a<1e-12)return null
        val b=p.dot(v);if(b>=0)return null
        val disc=b*b-a*c;if(disc<=0)return null
        val t=(-b-sqrt(disc))/a
        return if(t>=-1e-7 && t<=1.0)t.coerceAtLeast(0.0) else null
    }
    fun projectileDamage(p:Projectile,hit:Vec3=p.position()):Float=when(p){
        is TaczBulletAccess -> p.`helldivers$shieldDamage`(hit)
        is IBulletProperties -> p.getDamage().coerceAtLeast(0f)
        is ThrownTrident -> 8f
        is AbstractArrow -> (p.baseDamage*p.deltaMovement.length()).toFloat().coerceAtLeast(1f)
        is SmallFireball -> 5f
        is Fireball -> 6f
        is FireworkRocketEntity -> 0f
        is Snowball,is ThrownEgg,is ThrownEnderpearl,is ThrownPotion,is ThrownExperienceBottle -> 0f
        else -> 8f
    }
    @SubscribeEvent fun tick(event:net.neoforged.neoforge.event.tick.LevelTickEvent.Pre){
        val level=event.level as? ServerLevel ?: return
        val shields = loaded[level].orEmpty().filter { it.shieldOnline && !it.isRemoved }
        val wearers = level.players().filter { ShieldPackCharge.online(it) || DirectionalShield.active(it) || BallisticShield.raised(it) || BallisticShield.onBack(it) != null }
        if (shields.isEmpty() && wearers.isEmpty()) return
        // TACZ inserts the sphere into its own sorted, block-clipped ray hits.
        // Sweeping it here would absorb before nearer entities and miss newly spawned bullets.
        // Absorption removes entities and fires the leave event during this sweep.
        for (projectile in projectiles[level]?.toList().orEmpty()) intercept(projectile, shields, wearers)
    }
    data class Impact(val target: Entity, val location: Vec3)

    fun findImpact(level: ServerLevel, projectile: Projectile, from: Vec3, to: Vec3): Impact? =
        nearest(projectile, from, to, loaded[level].orEmpty(), level.players())

    private fun nearest(projectile: Projectile, from: Vec3, to: Vec3,
                        shields: Collection<ShieldGeneratorEntity>, wearers: List<ServerPlayer>): Impact? {
        var target: Entity? = null
        var fraction = Double.POSITIVE_INFINITY
        fun consider(entity: Entity, t: Double) {
            if (t < fraction) {
                target = entity
                fraction = t
            }
        }
        for (shield in shields) {
            if (shield.shieldOnline && !shield.isRemoved) {
                val t = entry(from, to, shield.shieldCenter(), ShieldGeneratorEntity.RADIUS) ?: continue
                consider(shield, t)
            }
        }
        val firearm = projectile is IBulletProperties || projectile is TaczBulletAccess
        for (wearer in wearers) {
            if (projectile.owner == wearer) continue
            val center = ShieldPackCharge.center(wearer)
            val sphere = entry(from, to, center, ShieldPackCharge.RADIUS)
            if (sphere != null && sphere < fraction && ShieldPackCharge.online(wearer)) consider(wearer, sphere)
            if (DirectionalShield.active(wearer)) {
                DirectionalShield.surface(wearer).entry(from, to)?.let { consider(wearer, it) }
            }
            BallisticShield.projectileFace(wearer, firearm, projectile)?.intersection(from, to)?.let { consider(wearer, it) }
        }
        return target?.let { Impact(it, from.lerp(to, fraction)) }
    }

    fun absorbImpact(projectile: Projectile, target: Entity, point: Vec3): Boolean = when (target) {
        is ShieldGeneratorEntity -> atSurface(point, target.shieldCenter(), ShieldGeneratorEntity.RADIUS) &&
            target.absorb(projectileDamage(projectile, point), point)
        is ServerPlayer -> when {
            DirectionalShield.active(target) && DirectionalShield.surface(target).contains(point) ->
                DirectionalShield.absorb(target, projectileDamage(projectile, point), point)
            BallisticShield.projectileFace(target, projectile is IBulletProperties || projectile is TaczBulletAccess, projectile)
                ?.contains(point) == true -> {
                val rear = BallisticShield.onBack(target) != null
                BallisticShield.absorb(target, projectileDamage(projectile, point), rear).also { absorbed ->
                    if (absorbed) target.playSound(net.minecraft.sounds.SoundEvents.SHIELD_BLOCK, .9f, 1f)
                }
            }
            atSurface(point, ShieldPackCharge.center(target), ShieldPackCharge.RADIUS) ->
                ShieldPackCharge.absorb(target, projectileDamage(projectile, point), point)
            else -> false
        }
        else -> false
    }

    /** Detonate at the intercepted position using the projectile's native payload. */
    fun detonateImpact(projectile: Projectile, point: Vec3) {
        when (projectile) {
            is TaczBulletAccess -> projectile.`helldivers$detonateAtShield`(point)
            is FastThrowableProjectile -> if (projectile.getExplosionDamage() > 0f && projectile.getExplosionRadius() > 0f) {
                projectile.causeExplode(point)
                projectile.causeRangedEffects(point)
            }
            is LargeFireball, is WitherSkull, is FireworkRocketEntity, is AbstractWindCharge -> {
                val face = Direction.getNearest(-projectile.deltaMovement.x, -projectile.deltaMovement.y, -projectile.deltaMovement.z)
                (projectile as ProjectileImpactAccess).invokeHelldiversOnHit(
                    BlockHitResult(point, face, BlockPos.containing(point), false))
            }
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    fun blast(event: ExplosionEvent.Detonate) {
        val level = event.level as? ServerLevel ?: return
        val explosion = event.explosion
        Demolition.protect(level, explosion.directSourceEntity, event.affectedBlocks)
        GunPack.blast(level, explosion.directSourceEntity, explosion.center())
        if (explosion is CustomExplosion && explosion.directSourceEntity is C4ChargeEntity && explosion.damage == 0f) {
            // SentryExplosion already resolved the C4 blast, including shield interception.
            event.affectedEntities.clear()
            return
        }
        if (explosion is CustomExplosion && (explosion.directSourceEntity is HellbombEntity ||
                explosion.directSourceEntity is ArmedHellbombBackpackEntity)) return
        val origin = explosion.center()
        val diameter = explosion.radius() * 2.0
        if (diameter <= 0.0) return
        excludeCoveredBlastTargets(level, origin, event.affectedEntities) { distance ->
            val exposure = (1 - distance / diameter).coerceAtLeast(0.0)
            when (explosion) {
                is CustomExplosion -> ((exposure * exposure + exposure) * .5 * explosion.damage).toFloat()
                is TaczExplosionAccess -> (1 - distance * 2 / diameter).coerceAtLeast(0.0).toFloat() *
                    explosion.`helldivers$getBlastDamage`()
                else -> if (exposure > 0) ((exposure * exposure + exposure) * 3.5 * diameter + 1).toFloat() else 0f
            }
        }
    }

    fun excludeCoveredBlastTargets(level: ServerLevel, origin: Vec3, targets: MutableList<Entity>,
                                   damageAt: (Double) -> Float) {
        val radius = ShieldGeneratorEntity.RADIUS
        for (shield in loaded[level].orEmpty()) {
            if (!shield.shieldOnline || shield.isRemoved) continue
            val center = shield.shieldCenter()
            val distance = center.distanceTo(origin)
            // The shield's interior stays exposed to explosions originating inside it.
            if (distance < radius - 1e-5) continue
            val damage = damageAt((distance - radius).coerceAtLeast(0.0))
            if (damage <= 0f) continue
            val point = center.add(center.vectorTo(origin).scale(radius / distance))
            if (shield.absorb(damage, point)) targets.removeIf { it.position().distanceToSqr(center) < radius * radius }
        }
    }

    @SubscribeEvent
    fun sonicBoom(event: LivingIncomingDamageEvent) {
        if (absorbSonicBoom(event.entity, event.source, event.amount)) event.isCanceled = true
    }

    fun absorbSonicBoom(target: LivingEntity, source: DamageSource, damage: Float): Boolean {
        if (!source.`is`(DamageTypes.SONIC_BOOM) || damage <= 0f) return false
        val player = target as? ServerPlayer ?: return false
        val warden = source.entity as? Warden ?: return false
        if (player.abilities.invulnerable || player.isInvulnerableTo(source) || !DirectionalShield.active(player)) return false

        val origin = warden.position().add(warden.attachments.get(EntityAttachment.WARDEN_CHEST, 0, warden.yRot))
        val destination = player.eyePosition
        val fraction = DirectionalShield.surface(player).entry(origin, destination) ?: return false
        return DirectionalShield.absorb(player, damage, origin.lerp(destination, fraction))
    }

    private fun atSurface(point: Vec3, center: Vec3, radius: Double): Boolean =
        abs(point.distanceToSqr(center) - radius * radius) <= 1e-4

    fun intercept(p: Projectile, shields: List<ShieldGeneratorEntity>, wearers: List<ServerPlayer> = emptyList()): Boolean {
        if (p.isRemoved || p.level().isClientSide) return false
        val from = p.position()
        val to = from.add(p.deltaMovement)
        val impact = nearest(p, from, to, shields, wearers) ?: return false
        val point = impact.location
        val block = p.level().clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
        if (block.type != HitResult.Type.MISS && block.location.distanceToSqr(from) < point.distanceToSqr(from) - 1e-6) return false
        if (!absorbImpact(p, impact.target, point)) return false
        p.setPos(point)
        detonateImpact(p, point)
        p.discard()
        return true
    }
}
