package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.api.event.RenderPlayerArmEvent
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.DirectionalShield
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.client.event.RenderHandEvent
import net.minecraftforge.api.distmarker.Dist
import java.util.WeakHashMap
import kotlin.math.exp

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object DirectionalShieldVisual {
    private data class Fade(val raised: Boolean, val changed: Double, val start: Float) {
        fun strength(now: Double): Float {
            val mix = ((now - changed) / 4.0).coerceIn(0.0, 1.0)
            val smooth = (mix * mix * (3.0 - 2.0 * mix)).toFloat()
            return start + ((if (raised) 1f else 0f) - start) * smooth
        }
    }

    private val fades = WeakHashMap<Player, Fade>()

    val itemRenderer by lazy {
        val client = Minecraft.getInstance()
        object : BlockEntityWithoutLevelRenderer(client.blockEntityRenderDispatcher, client.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                pose.pushPose()
                pose.translate(.5, .5, .5)
                drawDevice(pose, buffers, light)
                pose.popPose()
            }
        }
    }

    private fun drawDevice(pose: PoseStack, buffers: MultiBufferSource, light: Int) =
        MachineMesh.draw("directional_shield", "", 0f, pose, buffers, light)

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun hand(event: RenderHandEvent) {
        if (event.hand != InteractionHand.OFF_HAND) return
        val player = Minecraft.getInstance().player ?: return
        if (wearingShieldWithGun(player)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun superbWarfareArm(event: RenderPlayerArmEvent) {
        if (event.arm != HumanoidArm.LEFT || !event.transformType.firstPerson() ||
            !wearingShieldWithGun(event.localPlayer)) return
        val pose = event.stack
        val bone = event.bone
        pose.pushPose()
        // The event provides the animated bone pose before SBW applies the vanilla arm pivot.
        val y = if (event.useOldHandRender) 2f else 9f
        pose.translate((bone.pivotX - 1) / 16.0, (bone.pivotY + y) / 16.0, bone.pivotZ / 16.0)
        if (!event.useOldHandRender) {
            pose.mulPose(Axis.YP.rotationDegrees(180f))
            pose.mulPose(Axis.ZP.rotationDegrees(180f))
        }
        drawOnForearm(pose, event.currentBuffer, event.packedLightIn)
        pose.popPose()
    }

    @JvmStatic
    fun gunLeftArm(player: Player, arm: ModelPart, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        if (player.mainHandItem.item is GunItem || !wearingShieldWithGun(player)) return
        pose.pushPose()
        arm.translateAndRotate(pose)
        drawOnForearm(pose, buffers, light)
        pose.popPose()
    }

    private fun wearingShieldWithGun(player: Player): Boolean =
        !player.isPassenger && DirectionalShield.equipped(player) != null && DirectionalShield.holdingGun(player)

    private fun drawOnForearm(pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        pose.translate(.21875, .390625, 0.0)
        // The emitter faces local -Z; point it out from the left arm along +X.
        pose.mulPose(Axis.YP.rotationDegrees(-90f))
        pose.mulPose(Axis.ZP.rotationDegrees(180f))
        drawDevice(pose, buffers, light)
    }

    class WornLayer(parent: RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) :
        RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
        override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer,
                            swing: Float, amount: Float, partial: Float, age: Float, yaw: Float, pitch: Float) {
            if (player.isInvisible || DirectionalShield.equipped(player) == null) return
            pose.pushPose()
            parentModel.leftArm.translateAndRotate(pose)
            drawOnForearm(pose, buffers, light)
            pose.popPose()
        }
    }

    fun visible(player: Player): Boolean =
        DirectionalShield.active(player) || (DirectionalShield.equipped(player) != null && fades.containsKey(player))

    fun render(player: Player, partial: Float, camera: Vec3, pose: PoseStack, buffers: MultiBufferSource,
               shader: ShaderInstance, flush: Runnable) {
        val stack = DirectionalShield.equipped(player) ?: run {
            fades.remove(player)
            return
        }
        if (player.distanceToSqr(camera.x, camera.y, camera.z) > 6400) return
        val tick = player.level().gameTime
        val now = tick + partial.toDouble()
        val charge = DirectionalShield.charge(stack)
        val raised = DirectionalShield.aiming(player) && charge.health(tick) > 0f
        val old = fades[player]
        if (old == null && !raised) return
        val fade = if (old?.raised == raised) old else Fade(raised, now, old?.strength(now) ?: 0f)
        val strength = fade.strength(now)
        if (!raised && strength <= 0f) {
            fades.remove(player)
            return
        }
        fades[player] = fade
        if (strength <= 0f) return

        val client = Minecraft.getInstance()
        val firstPerson = client.options.cameraType.isFirstPerson &&
            client.gameRenderer.mainCamera.entity === player
        val surface = DirectionalShield.surface(player, partial)
        val hit = charge.impact
        val age = (now - charge.lastHit) / 20.0
        shader.getUniform("EffectMode")?.set(if (firstPerson) 4f else 3f)
        shader.getUniform("EffectTime")?.set((now / 20 % 1000).toFloat())
        shader.getUniform("Strength")?.set(strength)
        shader.getUniform("BreakFlash")?.set(if (charge.health(tick) == 0f && age in 0.0..1.0)
            exp(-age * 11).toFloat() else 0f)
        val out = buffers.getBuffer(ShieldRenderTypes.ENERGY)
        if (firstPerson) {
            val aspect = client.window.width.toFloat() / client.window.height.coerceAtLeast(1)
            val eyeOffset = player.eyePosition.subtract(surface.center).dot(surface.up).toFloat()
            shader.getUniform("Hit0")?.set(-hit.x.toFloat(), hit.y.toFloat() - eyeOffset, 0f, age.toFloat())
            fun corner(x: Float, y: Float) {
                out.vertex(x.toDouble(), y.toDouble(), -1.0).color(1f, 1f, 1f, 1f).uv(x * aspect, y).endVertex()
            }
            corner(-1f, -1f)
            corner(1f, -1f)
            corner(1f, 1f)
            corner(-1f, 1f)
            flush.run()
            return
        }
        shader.getUniform("Hit0")?.set(hit.x.toFloat(), hit.y.toFloat(), 0f, age.toFloat())
        val matrix = pose.last().pose()
        for (cell in DirectionalShield.cells) {
            fun vertex(p: DirectionalShield.Point, edge: Float, outer: Float) {
                val point = surface.point(p.x, p.y).subtract(camera)
                out.vertex(matrix, point.x.toFloat(), point.y.toFloat(), point.z.toFloat())
                    .color(edge, outer, 0f, 1f).uv(p.x.toFloat(), p.y.toFloat()).endVertex()
            }
            for (index in cell.corners.indices) {
                val outer = if (cell.edge[index]) 1f else 0f
                val next = cell.corners[(index + 1) % 6]
                vertex(cell.center, 0f, 0f)
                vertex(cell.corners[index], 1f, outer)
                vertex(next, 1f, outer)
                vertex(next, 1f, outer)
            }
        }
        flush.run()
    }
}
