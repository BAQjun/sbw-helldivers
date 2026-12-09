package com.example.sbwhelldiver.entity

import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

/** Short, collision-checked flight legs. An obstructed route gets a bounded waypoint search. */
internal class GuardDogFlightPath(private val drone: Entity) {
    private var waypoint: Vec3? = null
    private var nextSearchTick = 0

    fun reset() {
        waypoint = null
        nextSearchTick = 0
    }

    fun next(destination: Vec3): Vec3? {
        val start = drone.position()
        val delta = destination.subtract(start)
        val goal = if (delta.lengthSqr() > 36.0) start.add(delta.normalize().scale(6.0)) else destination
        if (clear(start, goal)) {
            waypoint = null
            return goal
        }
        waypoint?.let {
            if (start.distanceToSqr(it) > .0225 && clear(start, it)) return it
            waypoint = null
        }
        if (drone.tickCount < nextSearchTick) return null
        nextSearchTick = drone.tickCount + 6

        val forward = delta.normalize()
        val lateral = Vec3(-forward.z, 0.0, forward.x).normalize()
        val side = if (lateral.lengthSqr() > 0.0) lateral else Vec3(1.0, 0.0, 0.0)
        val up = Vec3(0.0, 1.0, 0.0)
        val directions = listOf(side, side.reverse(), up, up.reverse(), side.add(up).normalize(), up.subtract(side).normalize())
        for (radius in listOf(1.0, 2.25)) {
            // Try a lateral step before trying a diagonal, since a drone at a wall cannot advance yet.
            for (advance in listOf(0.0, 1.25)) {
                val base = start.add(forward.scale(advance))
                for (direction in directions) {
                    val candidate = base.add(direction.scale(radius))
                    if (clear(start, candidate) && clear(candidate, goal)) {
                        waypoint = candidate
                        return candidate
                    }
                }
            }
        }
        return null
    }

    fun clear(from: Vec3, to: Vec3): Boolean {
        val level = drone.level()
        val delta = to.subtract(from)
        // Ignore boundary contact. Test the swept hull, rather than a ray through its center.
        val hull = drone.boundingBox.move(from.subtract(drone.position())).deflate(1e-5)
        val bounds = hull.expandTowards(delta)
        if (!level.isInWorldBounds(BlockPos.containing(to)) || !level.worldBorder.isWithinBounds(bounds)) return false
        if (!level.hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) return false

        val start = hull.center
        val end = start.add(delta)
        for (shape in level.getBlockCollisions(drone, bounds)) {
            for (box in shape.toAabbs()) {
                val expanded = box.inflate(hull.xsize * .5, hull.ysize * .5, hull.zsize * .5)
                if (expanded.contains(start) || expanded.contains(end) || expanded.clip(start, end).isPresent) return false
            }
        }
        return true
    }
}
