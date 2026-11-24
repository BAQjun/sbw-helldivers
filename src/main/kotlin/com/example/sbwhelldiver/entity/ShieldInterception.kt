package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.ShieldPackCharge
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import com.example.sbwhelldiver.compat.TaczBulletAccess
import com.atsuishio.superbwarfare.entity.projectile.IBulletProperties
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.projectile.*
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraftforge.event.TickEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import kotlin.math.*

/** Sweeps actual projectile motion before its entity tick: fast bullets cannot tunnel through the shell. */
@Mod.EventBusSubscriber(modid=MOD_ID)
object ShieldInterception {
    // Track loaded generators instead of scanning every mob/item in every world
    // twenty times per second, including worlds with no shields at all.
    private val loaded=java.util.IdentityHashMap<ServerLevel,MutableSet<ShieldGeneratorEntity>>()
    private val projectiles = java.util.IdentityHashMap<ServerLevel, MutableSet<Projectile>>()

    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    fun joined(event:net.minecraftforge.event.entity.EntityJoinLevelEvent){
        val level = event.level as? ServerLevel ?: return
        when (val entity = event.entity) {
            is ShieldGeneratorEntity -> loaded.getOrPut(level) { linkedSetOf() }.add(entity)
            is Projectile -> if (entity !is TaczBulletAccess) projectiles.getOrPut(level) { linkedSetOf() }.add(entity)
        }
    }

    @SubscribeEvent fun left(event:net.minecraftforge.event.entity.EntityLeaveLevelEvent) {
        val level = event.level as? ServerLevel ?: return
        when (val entity = event.entity) {
            is ShieldGeneratorEntity -> loaded[level]?.remove(entity)
            is Projectile -> projectiles[level]?.remove(entity)
        }
    }

    @SubscribeEvent fun unload(event:net.minecraftforge.event.level.LevelEvent.Unload) {
        val level = event.level as? ServerLevel ?: return
        loaded.remove(level)
        projectiles.remove(level)
    }

    @SubscribeEvent fun stopped(event:net.minecraftforge.event.server.ServerStoppedEvent) {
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
        is IBulletProperties -> (p.getDamage()+p.getExplosionDamage()).coerceAtLeast(0f)
        is ThrownTrident -> 8f
        is AbstractArrow -> (p.baseDamage*p.deltaMovement.length()).toFloat().coerceAtLeast(1f)
        is SmallFireball -> 5f
        is Fireball -> 6f
        is Snowball,is ThrownEgg,is ThrownEnderpearl,is ThrownPotion,is ThrownExperienceBottle -> 0f
        else -> 8f
    }
    @SubscribeEvent fun tick(event:TickEvent.LevelTickEvent){
        val level=event.level as? ServerLevel ?: return
        if(event.phase!=TickEvent.Phase.START)return
        val shields = loaded[level].orEmpty().filter { it.shieldOnline && !it.isRemoved }
        val wearers = level.players().filter(ShieldPackCharge::online)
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
        for (wearer in wearers) {
            if (projectile.owner == wearer) continue
            val center = ShieldPackCharge.center(wearer)
            val t = entry(from, to, center, ShieldPackCharge.RADIUS) ?: continue
            if (t < fraction && ShieldPackCharge.online(wearer)) consider(wearer, t)
        }
        return target?.let { Impact(it, from.lerp(to, fraction)) }
    }

    fun absorbImpact(projectile: Projectile, target: Entity, point: Vec3): Boolean = when (target) {
        is ShieldGeneratorEntity -> atSurface(point, target.shieldCenter(), ShieldGeneratorEntity.RADIUS) &&
            target.absorb(projectileDamage(projectile, point), point)
        is ServerPlayer -> atSurface(point, ShieldPackCharge.center(target), ShieldPackCharge.RADIUS) &&
            ShieldPackCharge.absorb(target, projectileDamage(projectile, point), point)
        else -> false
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
        p.discard() // Absorption does not invoke explosive projectile impact handlers.
        return true
    }
}
