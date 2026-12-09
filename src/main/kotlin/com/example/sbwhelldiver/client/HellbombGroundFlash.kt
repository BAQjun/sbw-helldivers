package com.example.sbwhelldiver.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

internal class HellbombGroundFlash private constructor(
    private val origin: Vec3, private val radius: Int, private val surfaces: List<Surface>
) {
    private data class Surface(
        val left: Float, val right: Float, val y: Float, val front: Float, val back: Float
    )

    fun draw(vertices: VertexConsumer, pose: PoseStack.Pose, camera: Vec3, age: Float, white: Float) {
        val progress = (age / DURATION).coerceIn(0f, 1f)
        val intensity = Mth.lerp(white, .53f * (1f - progress).pow(1.8f), 1f)
        val green = Mth.lerp(white, 163f - progress * 68f, 252f).roundToInt()
        val blue = Mth.lerp(white, 71f - progress * 48f, 232f).roundToInt()
        val baseX = (origin.x - camera.x).toFloat()
        val baseY = (origin.y - camera.y).toFloat()
        val baseZ = (origin.z - camera.z).toFloat()
        val radiusSquared = radius.toFloat() * radius
        fun vertex(x: Float, y: Float, z: Float) {
            val distanceSquared = x * x + z * z + 3f * y * y
            val falloff = (1f - distanceSquared / radiusSquared).coerceIn(0f, 1f).pow(1.6f)
            val alpha = (intensity * falloff * 255f).roundToInt()
            val px = baseX + x
            val py = baseY + y
            val pz = baseZ + z
            vertices.vertex(pose.pose(), px, py, pz).color(255, green, blue, alpha).endVertex()
        }
        for (surface in surfaces) {
            vertex(surface.left, surface.y, surface.front)
            vertex(surface.left, surface.y, surface.back)
            vertex(surface.right, surface.y, surface.back)
            vertex(surface.right, surface.y, surface.front)
        }
    }

    companion object {
        const val DURATION = 12f

        fun capture(world: ClientLevel, origin: Vec3, floor: Double, radius: Int): HellbombGroundFlash? {
            val cameraEntity = Minecraft.getInstance().cameraEntity ?: return null
            if (cameraEntity.distanceToSqr(origin) > 80.0 * 80.0) return null

            val centerX = Mth.floor(origin.x)
            val centerZ = Mth.floor(origin.z)
            val pos = BlockPos.MutableBlockPos()
            val surfaces = ArrayList<Surface>()
            for (z in centerZ - radius..centerZ + radius) {
                for (x in centerX - radius..centerX + radius) {
                    val dx = x + .5 - origin.x
                    val dz = z + .5 - origin.z
                    if (dx * dx + dz * dz > radius * radius) continue
                    if (!world.hasChunk(x shr 4, z shr 4)) continue
                    val y = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
                    if (abs(y + 1 - floor) > 9) continue
                    pos.set(x, y, z)
                    val shape = world.getBlockState(pos).getShape(world, pos)
                    if (shape.isEmpty) continue
                    val bounds = shape.bounds()
                    surfaces.add(Surface(
                        (x + bounds.minX - origin.x).toFloat(), (x + bounds.maxX - origin.x).toFloat(),
                        (y + bounds.maxY + .007 - origin.y).toFloat(),
                        (z + bounds.minZ - origin.z).toFloat(), (z + bounds.maxZ - origin.z).toFloat()
                    ))
                }
            }
            return HellbombGroundFlash(origin, radius, surfaces)
        }
    }
}
