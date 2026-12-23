package com.example.sbwhelldiver.entity

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.function.BiConsumer
import kotlin.math.sqrt

/** Explosion force, independent of entity damage and ordinary terrain damage.
 * https://helldivers.wiki.gg/wiki/Demolition (explosion column, not projectile).
 */
internal object Demolition {
    fun force(source: Entity): Int = when (source) {
        is HellbombEntity, is ArmedHellbombBackpackEntity -> 60
        is OrbitalFieldShellEntity -> when (source.fieldSettings.kind) {
            MortarFieldEntity.Kind.GAS -> 50
            MortarFieldEntity.Kind.EMS -> 30
            else -> 0
        }
        is OrbitalNapalmShellEntity -> 30
        is Eagle500kgBombEntity, is OrbitalPrecisionShellEntity -> 50
        is FrvEntity -> 50 // fuel detonation only
        is C4ChargeEntity, is SiloMissileEntity, is EagleBombEntity, is BastionShellEntity -> 40
        is AntiPersonnelMineEntity -> if (source.kind == AntiPersonnelMineEntity.Kind.ANTI_TANK) 40 else 30
        is SentryHellpodEntity -> 20
        is AbstractHellpodEntity -> 0
        is SentryRocketEntity, is SentryCannonShellEntity, is MortarShellEntity, is PatriotEntity -> 30
        else -> GunPack.demolition(source)
    }

    fun effective(power: Int, distance: Double, inner: Double, outer: Double, wide: Boolean): Double {
        if (distance <= inner + 1e-6) return power.toDouble()
        if (distance >= outer) return 0.0
        val x = (distance - inner) / (outer - inner)
        return power * (1.0 - if (wide) x * x else sqrt(x))
    }

    fun threshold(heavy: Boolean, inside: Boolean) = if (inside && !heavy) 20 else 40

    private const val VENT = "bug_hole_vent"
    private const val CORE = "bug_hole_core_part"
    private const val SHELL = "bug_hole_shell_part"
    private fun name(state: BlockState): String? {
        val key = BuiltInRegistries.BLOCK.getKey(state.block)
        return key.path.takeIf { key.namespace == "termicraft" }
    }

    private val installed by lazy { BuiltInRegistries.BLOCK.keySet().any { it.namespace == "termicraft" && it.path == VENT } }

    // Keep generic terrain destruction from removing the core before the threshold check.
    fun protect(level: ServerLevel, source: Entity?, blocks: MutableList<BlockPos>) {
        if (source == null || !installed || (force(source) == 0 && !GunPack.matches(source))) return
        blocks.removeIf { pos ->
            level.hasChunkAt(pos) && when (name(level.getBlockState(pos))) {
                CORE, VENT, SHELL -> true
                else -> false
            }
        }
    }

    // Use Termicraft's own placement callback to identify the actual shell for
    // each facing. Never place the template or sweep arbitrary terrain blocks.
    private val layouts = mutableMapOf<Pair<Direction, Boolean>, List<BlockPos>>()
    private fun layout(facing: Direction, heavy: Boolean): List<BlockPos> =
        layouts.getOrPut(facing to heavy) {
            val cells = mutableMapOf<BlockPos, BlockState>()
            try {
                val template = Class.forName("com.termicraft.worldgen.nest.BugHoleStructureTemplate")
                val method = template.getDeclaredMethod(if (heavy) "buildHeavyHole" else "buildLightHole",
                    BlockPos::class.java, Direction::class.java, BiConsumer::class.java)
                if (method.trySetAccessible()) method.invoke(null, BlockPos.ZERO, facing,
                    BiConsumer<BlockPos, BlockState> { pos, state -> cells[pos.immutable()] = state })
            } catch (failure: ReflectiveOperationException) {
                com.mojang.logging.LogUtils.getLogger().warn("Termicraft shell layout unavailable, only core hits will register", failure)
                cells.clear()
            }
            cells.filterValues { name(it) == SHELL }.keys.toList()
        }

    // The light tunnel is three blocks wide. Its floor steps up as it opens.
    private fun inside(delta: Vec3, facing: Direction): Boolean {
        val forward = delta.x * facing.stepX + delta.z * facing.stepZ
        val side = delta.z * facing.stepX - delta.x * facing.stepZ
        if (forward !in -.501..3.501 || kotlin.math.abs(side) > 1.501) return false
        val floor = if (forward <= 1.501) 0 else if (forward <= 2.501) 1 else 2
        val ceiling = if (forward <= .501) 3 else if (forward <= 2.501) 4 else 6
        return delta.y >= floor - .501 && delta.y <= ceiling + .501
    }

    fun blast(level: ServerLevel, source: Entity, at: Vec3, inner: Double, outer: Double, power: Int = force(source)) {
        if (power < 20 || outer <= 0.0 || !installed || !outer.isFinite() || !inner.isFinite()) return
        val wide = source is Eagle500kgBombEntity || power == 60
        val reach = (if (power < 40) outer + 7 else outer + 18).coerceAtLeast(1.0)
        val min = BlockPos.containing(at.add(-reach, 0.0, -reach))
        val max = BlockPos.containing(at.add(reach, 0.0, reach))
        val vents = mutableListOf<BlockPos>()
        for (x in (min.x shr 4)..(max.x shr 4)) for (z in (min.z shr 4)..(max.z shr 4)) {
            val chunk = level.chunkSource.getChunkNow(x, z) ?: continue
            for ((pos, be) in chunk.blockEntities) {
                if (!be.isRemoved && pos.closerToCenterThan(at, reach) && name(be.blockState) == VENT) vents.add(pos)
            }
        }
        for (pos in vents) {
            val state = level.getBlockState(pos)
            if (name(state) != VENT) continue
            val heavy = state.values.entries.firstOrNull { it.key.name == "heavy" }?.value as? Boolean ?: continue
            if (heavy && power < 40) continue
            val facing = state.values.entries.firstOrNull { it.key.name == "facing" }?.value as? Direction ?: continue
            val base = if (heavy) {
                val be = level.getBlockEntity(pos) ?: continue
                runCatching { be.javaClass.getMethod("getOriginCorePos").invoke(be) as BlockPos }.getOrDefault(pos)
            } else pos
            val center = Vec3.atCenterOf(base)
            val internal = !heavy && inside(at.subtract(center), facing)
            if (power < threshold(heavy, internal)) continue
            fun reached(cell: BlockPos, core: Boolean): Boolean {
                val distance = SentryExplosion.distanceToBody(at, AABB(cell))
                val required = threshold(heavy, internal || core)
                if (effective(power, distance, inner, outer, wide) < required || !level.hasChunkAt(cell)) return false
                val block = level.getBlockState(cell)
                if (core) {
                    if (cell != pos && name(block) != CORE) return false
                } else if (name(block) != SHELL || block.values.values.any { it.toString().equals("collapsed", true) }) return false
                if (distance < .001) return true
                // Never probe an unloaded chunk between a distant blast and a nest.
                val end = Vec3.atCenterOf(cell)
                val steps = kotlin.math.ceil(distance / 4).toInt()
                for (step in 1 until steps) {
                    if (!level.hasChunkAt(BlockPos.containing(at.lerp(end, step.toDouble() / steps)))) return false
                }
                val hit = level.clip(ClipContext(at, Vec3.atCenterOf(cell), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source))
                return hit.type == HitResult.Type.MISS || hit.blockPos == cell
            }
            val cores = if (heavy) BlockPos.betweenClosed(base.offset(-1,-1,-1), base.offset(1,1,1)).map { it.immutable() }
                else listOf(pos)
            if (!cores.all { level.hasChunkAt(it) }) continue
            if (cores.none { reached(it, true) } && layout(facing, heavy).none { reached(base.offset(it), false) }) continue
            // Removing the vent first relocates it to a surviving heavy core.
            for (cell in cores) if (cell != pos && name(level.getBlockState(cell)) == CORE) level.removeBlock(cell, false)
            if (name(level.getBlockState(pos)) == VENT) level.removeBlock(pos, false)
        }
    }
}
