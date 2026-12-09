package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleVecUtils
import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import com.example.sbwhelldiver.LOGGER
import net.minecraft.core.BlockPos
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import org.joml.Vector3f
import com.example.sbwhelldiver.entity.FrvEntity
import com.example.sbwhelldiver.entity.GuardDogEntity
import com.example.sbwhelldiver.entity.SentryBulletEntity
import net.minecraft.world.phys.Vec3

/** Native ballistics and tracer colours, with the visible geometry centred on the real flight path. */
class SentryBulletRenderer(context: EntityRendererProvider.Context) : EntityRenderer<ProjectileEntity>(context) {
    override fun getTextureLocation(entity: ProjectileEntity) = TEXTURE
    override fun shouldRender(entity: ProjectileEntity, frustum: Frustum, x: Double, y: Double, z: Double) = true
    override fun getBlockLightLevel(entity: ProjectileEntity, pos: BlockPos) = 15
    override fun render(entity: ProjectileEntity, yaw: Float, partial: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val model = entity.modelInstance ?: return
        val velocity = entity.deltaMovement
        if (velocity.lengthSqr() < 1e-8) return
        val bullet = entity as? SentryBulletEntity
        if (bullet != null) {
            when (val emitter = entity.level().getEntity(bullet.emitterId)) {
                is FrvEntity -> {
                    // Use the same interpolation samples as the entity render origin.
                    val previous = Vec3(bullet.xOld, bullet.yOld, bullet.zOld)
                    val position = previous.lerp(bullet.position(), partial.toDouble())
                    val step = bullet.position().subtract(previous)
                    val direction = (if (step.lengthSqr() > 1e-8) step else velocity).normalize()
                    val travelled = position.subtract(bullet.launchPosition).dot(direction)
                    val length = minOf(.175 * velocity.length(), travelled)
                    if (length > 1e-6) {
                        val start = position.subtract(direction.scale(length))
                        drawTracer(bullet, position, start, position, pose, buffers, light)
                    }
                    return
                }
                is GuardDogEntity -> {
                    drawDroneTracer(bullet, emitter, partial, pose, buffers, light)
                    return
                }
            }
        }
        val origin = pose.last().pose().transformPosition(Vector3f())
        val direction = pose.last().pose().transformDirection(Vector3f(velocity.normalize().toVector3f()))
        val launch = (entity as? com.example.sbwhelldiver.entity.SentryBulletEntity)?.launchPosition ?: entity.position()
        val travelled = entity.getPosition(partial).subtract(launch).dot(velocity.normalize()).coerceAtLeast(0.0)
        // The tracer trails the bullet tip; it cannot already extend through the gun at birth.
        val length = minOf(0.7 * velocity.length() / 4.0, travelled.coerceAtLeast(0.15)).toFloat()
        val tipForward = (length - travelled).coerceAtLeast(0.0).toFloat()
        val expectedCenter = Vector3f(origin).add(Vector3f(direction).mul(tipForward-length/2))
        pose.pushPose()
        try {
            // A short newborn tracer starts at the muzzle and extends only forward.
            val forward = velocity.normalize().scale(tipForward.toDouble())
            pose.translate(forward.x,forward.y,forward.z)
            // Turret tracers must never inherit the owner's handheld-weapon render offset.
            pose.mulPose(Axis.YP.rotationDegrees(VehicleVecUtils.getYRotFromVector(velocity).toFloat()))
            pose.mulPose(Axis.XP.rotationDegrees(-VehicleVecUtils.getXRotFromVector(velocity).toFloat()))
            pose.scale(0.12f, 0.12f, length * 4)
            // Both cubes in SBW 0.8.9.1's projectile model are centred at Y=2, not Y=0.
            // Apply this in model space after scaling so the correction follows barrel pitch.
            pose.translate(0.0, -2.0 / 16.0, -2.0 / 16.0)
            val data = entity.entityData
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.energySwirl(TEXTURE,15f,15f)),
                light, OverlayTexture.NO_OVERLAY, data.get(ProjectileEntity.COLOR_R),
                data.get(ProjectileEntity.COLOR_G), data.get(ProjectileEntity.COLOR_B), 1f)
            // Inspect actual baked vertices, including all renderer transforms, in the opt-in client test.


        } finally {
            pose.popPose()
        }
    }

    private fun drawDroneTracer(bullet: SentryBulletEntity, drone: GuardDogEntity, partial: Float,
        pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val direction = bullet.deltaMovement.normalize()
        val age = bullet.tickCount + partial
        // A tracked drone interpolates independently of its fast projectile. Anchor
        // the newborn streak to the displayed gun, then release it into world space.
        val release = ((age - 1f) / 2f).coerceIn(0f, 1f)
        val weight = 1f - release * release * (3f - 2f * release)
        val offset = GuardDogVisual.firingMuzzle(drone, partial).subtract(bullet.launchPosition).scale(weight.toDouble())
        val position = bullet.getPosition(partial)
        val travelled = position.subtract(bullet.launchPosition).dot(direction).coerceAtLeast(0.0)
        val length = minOf(.7 * bullet.deltaMovement.length() / 4.0, travelled.coerceAtLeast(.15))
        val end = position.add(offset).add(direction.scale((length - travelled).coerceAtLeast(0.0)))
        val start = end.subtract(direction.scale(length))
        droneTracerObserver?.invoke(bullet, start, end)
        drawTracer(bullet, position, start, end, pose, buffers, light)
    }

    private fun drawTracer(bullet: SentryBulletEntity, position: Vec3, start: Vec3, end: Vec3,
        pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val direction = end.subtract(start).normalize()
        val side = direction.cross(if (kotlin.math.abs(direction.y) > .99) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)).normalize()
        val up = side.cross(direction).normalize()
        val consumer = buffers.getBuffer(RenderType.energySwirl(TEXTURE, 15f, 15f))
        val data = bullet.entityData
        fun shell(width: Double, r: Float, g: Float, b: Float) {
            val corners = listOf(side.add(up), side.subtract(up), side.scale(-1.0).subtract(up), up.subtract(side)).map { it.scale(width) }
            for (i in corners.indices) {
                val next = (i + 1) % 4
                val points = listOf(start.add(corners[i]), start.add(corners[next]), end.add(corners[next]), end.add(corners[i]))
                for ((j, point) in points.withIndex()) {
                    val local = point.subtract(position)
                    consumer.addVertex(pose.last(), local.x.toFloat(), local.y.toFloat(), local.z.toFloat())
                        .setColor(r, g, b, 1f).setUv(if (j == 1 || j == 2) 1f else 0f, if (j >= 2) 1f else 0f)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(), 0f, 1f, 0f)
                }
            }
        }
        // Explicitly centred geometry avoids the SBW model's off-centre Y pivot.
        shell(.015, data.get(ProjectileEntity.COLOR_R), data.get(ProjectileEntity.COLOR_G), data.get(ProjectileEntity.COLOR_B))
        shell(.0075, 1f, 1f, 1f)
    }

    companion object {
        internal var droneTracerObserver: ((SentryBulletEntity, Vec3, Vec3) -> Unit)? = null
        private val TEXTURE = ResourceLocation.fromNamespaceAndPath("superbwarfare", "textures/bedrock/projectile/projectile.png")
        var checkedVertices = 0
            private set
        val checkedSpawnMotion = mutableSetOf<Int>()
    }
}
