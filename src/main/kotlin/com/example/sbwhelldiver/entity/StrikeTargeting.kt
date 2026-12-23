package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.config.HelldiversConfig
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.TamableAnimal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.entity.PartEntity

internal object StrikeTargeting {
    data class Lock(val mob: LivingEntity, val point: Vec3)

    fun parent(hit: Entity) = (if (hit is PartEntity<*>) hit.parent else hit) as? LivingEntity

    // A multipart root may be a non-pickable proxy. Query parts too, including
    // those whose parent lies outside the search box.
    fun bodies(source: Entity, box: AABB) =
        source.level().getEntities(null as Entity?, box) {
            (it is LivingEntity && (!it.isMultipartEntity || it.isPickable) ||
                it is PartEntity<*> && it.isPickable && it.parent is LivingEntity) &&
                !it.isRemoved && !it.isSpectator && it.isAlive
        }

    fun candidates(source: Entity, center: Vec3, range: Double) =
        bodies(source, AABB(center, center).inflate(range)).mapNotNull(::parent).distinctBy { it.id }

    private fun active(part: Entity) = !part.isRemoved && part.isPickable && part.boundingBox.size > 0

    fun valid(source: Entity, owner: Entity?, mob: LivingEntity, center: Vec3, range: Double): Boolean {
        if (!mob.isAlive || mob.isRemoved || mob.isSpectator || mob.isInvulnerable ||
            mob is Player || mob is TamableAnimal && mob.isTame || mob.isAlliedTo(source) ||
            owner != null && (mob === owner || mob.isAlliedTo(owner))) return false
        val inRange = if (mob.isMultipartEntity)
            mob.parts.orEmpty().filterNotNull().any { active(it) && it.boundingBox.distanceToSqr(center) <= range * range } ||
                mob.isPickable && mob.boundingBox.distanceToSqr(center) <= range * range
        else mob.distanceToSqr(center) <= range * range
        return inRange && CombatHostility.isHostileTo(mob, owner as? LivingEntity, HelldiversConfig.attackNeutralMobs.get())
    }

    fun clear(source: Entity, origin: Vec3, point: Vec3): Boolean {
        val level = source.level()
        val start = if (origin.y > level.maxBuildHeight && origin.y > point.y)
            point.lerp(origin, ((level.maxBuildHeight + 1.0 - point.y) / (origin.y - point.y)).coerceIn(0.0, 1.0))
        else origin
        val steps = kotlin.math.ceil(start.subtract(point).horizontalDistance() / 8).toInt().coerceAtLeast(1)
        for (i in 0..steps) {
            if (!level.hasChunkAt(BlockPos.containing(point.lerp(start, i.toDouble() / steps)))) return false
        }
        return level.clip(ClipContext(start, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source)).type == HitResult.Type.MISS
    }

    fun aim(mob: LivingEntity, lowFirst: Boolean = false, visible: (Vec3) -> Boolean): Vec3? {
        if (mob.isMultipartEntity) {
            val parts = mob.parts.orEmpty().filterNotNull().filter(::active).sortedByDescending { it.boundingBox.size }
            if (parts.isNotEmpty()) return parts.firstNotNullOfOrNull { part ->
                val b = part.boundingBox
                b.center.takeIf(visible) ?: b.center.add(0.0, (b.maxY - b.minY) * .4, 0.0).takeIf(visible)
            }
            if (!mob.isPickable) return null
        }
        if (lowFirst) mob.position().add(0.0, minOf(.5, mob.bbHeight * .25), 0.0).takeIf(visible)?.let { return it }
        return mob.boundingBox.center.takeIf(visible) ?: mob.eyePosition.takeIf(visible)
    }

    fun acquire(source: Entity, owner: Entity?, center: Vec3, range: Double, origin: Vec3): Lock? =
        candidates(source, center, range).asSequence()
            .filter { valid(source, owner, it, center, range) }
            .sortedWith(compareByDescending<LivingEntity> { it.maxHealth }.thenBy { it.distanceToSqr(center) }.thenBy { it.id })
            .firstNotNullOfOrNull { mob ->
                aim(mob) { clear(source, origin, it) }?.let { Lock(mob, it) }
            }
}
