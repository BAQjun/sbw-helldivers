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
        val inRange = distanceSqr(mob, center) <= range * range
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

    fun distanceSqr(mob: LivingEntity, center: Vec3): Double {
        if (!mob.isMultipartEntity) return mob.distanceToSqr(center)
        var best = if (mob.isPickable) mob.boundingBox.distanceToSqr(center) else Double.POSITIVE_INFINITY
        for (part in mob.parts.orEmpty()) if (part != null && active(part))
            best = minOf(best, part.boundingBox.distanceToSqr(center))
        return best
    }

    class Spot(val point: Vec3, val bounds: AABB, val bodyId: Int, val sample: Int) {
        val aimBox get() = if (sample == 0) bounds else AABB(point, point).inflate(.06)
    }

    // Local coordinates, slightly inset so that a shot actually enters the hitbox.
    private val offsets = arrayOf(
        Vec3.ZERO, Vec3(0.0,.92,0.0), Vec3(-.92,0.0,0.0), Vec3(.92,0.0,0.0),
        Vec3(0.0,0.0,-.92), Vec3(0.0,0.0,.92), Vec3(0.0,-.92,0.0),
        Vec3(-.9,.9,-.9), Vec3(-.9,.9,.9), Vec3(.9,.9,-.9), Vec3(.9,.9,.9)
    )

    private fun probe(body: Entity, index: Int, visible: (Vec3) -> Boolean): Spot? {
        val b = body.boundingBox
        val v = offsets[index]
        val point = if (index == 0) b.center else Vec3(
            b.minX + b.xsize * (.5 + v.x * .5), b.minY + b.ysize * (.5 + v.y * .5),
            b.minZ + b.zsize * (.5 + v.z * .5))
        return if (visible(point)) Spot(point, b, body.id, index) else null
    }

    fun pick(mob: LivingEntity, previous: Spot? = null, visible: (Vec3) -> Boolean): Spot? {
        val root = !mob.isMultipartEntity || mob.isPickable
        if (root) probe(mob, 0, visible)?.let { return it }
        val parts = if (mob.isMultipartEntity) mob.parts else null
        if (previous != null) {
            val body = if (root && previous.bodyId == mob.id) mob else
                parts?.firstOrNull { it != null && it.id == previous.bodyId && active(it) }
            if (body != null && (body !== mob || previous.sample != 0))
                probe(body, previous.sample, visible)?.let { return it }
        }
        for (index in offsets.indices) {
            if (root && index != 0 && !(previous?.bodyId == mob.id && previous.sample == index))
                probe(mob, index, visible)?.let { return it }
            if (parts != null) for (part in parts) {
                if (part == null || !active(part) || previous?.bodyId == part.id && previous.sample == index) continue
                probe(part, index, visible)?.let { return it }
            }
        }
        return null
    }

    fun aim(mob: LivingEntity, visible: (Vec3) -> Boolean) = pick(mob, null, visible)?.point

    // One tracker per weapon. Only the sample index survives movement, never a stale line of sight.
    class Tracker {
        private var last: Spot? = null
        private var cursor = 0
        fun find(mob: LivingEntity, visible: (Vec3) -> Boolean): Spot? =
            pick(mob, last, visible)?.also { last = it }

        // Bound expensive full-cover searches. Resume at the next candidate on the next scan.
        fun <T : LivingEntity> scan(source: Entity, center: Vec3, range: Double, sortFrom: Vec3,
                                   type: Class<T>, eligible: (T) -> Boolean, lock: (T) -> Boolean): T? {
            val list = candidates(source, center, range).filterIsInstance(type).filter(eligible)
                .sortedBy { distanceSqr(it, sortFrom) }
            if (list.isEmpty()) { cursor = 0; return null }
            if (cursor >= list.size) cursor = 0
            repeat(minOf(8, list.size)) {
                val mob = list[cursor]
                cursor = (cursor + 1) % list.size
                if (lock(mob)) { cursor = 0; return mob }
            }
            return null
        }
    }

    fun acquire(source: Entity, owner: Entity?, center: Vec3, range: Double, origin: Vec3): Lock? =
        candidates(source, center, range).asSequence()
            .filter { valid(source, owner, it, center, range) }
            .sortedWith(compareByDescending<LivingEntity> { it.maxHealth }.thenBy { it.distanceToSqr(center) }.thenBy { it.id })
            .firstNotNullOfOrNull { mob ->
                aim(mob) { (!mob.isMultipartEntity || center.distanceToSqr(it) <= range * range) && clear(source, origin, it) }?.let { Lock(mob, it) }
            }
}
