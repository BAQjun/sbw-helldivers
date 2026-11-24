package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.api.event.RenderPlayerArmEvent
import com.atsuishio.superbwarfare.event.ClientEventHandler
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.DirectionalShield
import com.example.sbwhelldiver.item.DirectionalShieldItem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.ModList
import net.minecraftforge.client.event.InputEvent
import net.minecraftforge.client.event.RenderHandEvent
import net.minecraftforge.client.event.RenderPlayerEvent
import net.minecraftforge.api.distmarker.Dist
import org.joml.Matrix3f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.exp
import kotlin.math.sin

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object DirectionalShieldVisual {
    private data class Fade(val raised: Boolean, val changed: Double, val start: Float) {
        fun strength(now: Double): Float {
            val mix = ((now - changed) / 4.0).coerceIn(0.0, 1.0)
            val smooth = (mix * mix * (3.0 - 2.0 * mix)).toFloat()
            return start + ((if (raised) 1f else 0f) - start) * smooth
        }
    }

    private class HandMotion(private var sampledAt: Double) {
        private var position = 0.0
        private var velocity = 0.0

        fun sample(now: Double, raised: Boolean): Double {
            val elapsed = (now - sampledAt).coerceAtLeast(0.0)
            sampledAt = now
            val target = if (raised) 1.0 else 0.0
            val rate = if (raised) 1.0 else .78
            val offset = position - target
            // Critical damping keeps the arm's velocity continuous when use is interrupted.
            val drift = velocity + rate * offset
            val decay = exp(-rate * elapsed)
            position = target + (offset + drift * elapsed) * decay
            velocity = (velocity - rate * drift * elapsed) * decay
            return position.coerceIn(0.0, 1.0)
        }
    }

    private val fades = WeakHashMap<Player, Fade>()
    private val handPoses = WeakHashMap<Player, HandMotion>()
    // Match the reach of vanilla's resting empty left hand.
    private val loweredArm = forearmRotation(Vector3f(-.334f, .470f, -.817f), Vector3f(-.85f, .32f, -.41f))
    private val raisedArm = forearmRotation(Vector3f(.72f, .10f, -.22f), Vector3f(0f, .70f, -.71f))

    private fun forearmRotation(wristDirection: Vector3f, emitterDirection: Vector3f): Quaternionf {
        // The arm extends along local +Y and the emitter faces local +X.
        val alongArm = wristDirection.normalize()
        val outward = emitterDirection.sub(Vector3f(alongArm).mul(emitterDirection.dot(alongArm))).normalize()
        val cross = Vector3f(outward).cross(alongArm)
        return Quaternionf().setFromNormalized(
            Matrix3f().setColumn(0, outward).setColumn(1, alongArm).setColumn(2, cross)
        )
    }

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

    internal fun drawDevice(pose: PoseStack, buffers: MultiBufferSource, light: Int) =
        MachineMesh.draw("directional_shield", "", 0f, pose, buffers, light)

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun useShield(event: InputEvent.InteractionKeyMappingTriggered) {
        if (!event.isUseItem || event.hand != InteractionHand.MAIN_HAND) return
        val client = Minecraft.getInstance()
        val player = client.player ?: return
        val hand = DirectionalShield.hand(player) ?: return
        if (!DirectionalShield.canUseByHand(player, hand)) return
        val gameMode = client.gameMode ?: return
        if (!gameMode.useItem(player, hand).consumesAction()) return
        event.isCanceled = true
        event.setSwingHand(false)
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun hand(event: RenderHandEvent) {
        val client = Minecraft.getInstance()
        val player = client.player ?: return
        val shieldHand = DirectionalShield.hand(player)
        val renderingShieldStack = event.itemStack.item is DirectionalShieldItem
        if (shieldHand == null || player.isInvisible || wearingShieldWithGun(player)) {
            handPoses.remove(player)
            // The hand renderer can retain the previous stack during the equip animation.
            if (renderingShieldStack) event.isCanceled = true
            return
        }
        if (!renderingShieldStack) {
            if (event.itemStack.isEmpty && event.hand == InteractionHand.MAIN_HAND &&
                player.mainArm == HumanoidArm.LEFT && shieldHand == InteractionHand.OFF_HAND) {
                // The offhand shield renders the physical left arm itself.
                event.isCanceled = true
            }
            return
        }
        val wasCanceled = event.isCanceled
        event.isCanceled = true
        if (wasCanceled || event.hand != shieldHand) return
        val renderer = client.entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return
        val now = player.level().gameTime + event.partialTick.toDouble()
        val motion = handPoses.getOrPut(player) { HandMotion(now) }
        val progress = motion.sample(now, DirectionalShield.usingByHand(player))

        val pose = event.poseStack
        pose.pushPose()
        // Curve the shoulder's path slightly toward the camera's forward direction during the turn.
        val arc = 4.0 * progress * (1.0 - progress)
        val breath = sin(now * .13) * Mth.lerp(progress, .008, .003)
        pose.translate(
            Mth.lerp(progress, -.35, -.50),
            Mth.lerp(progress, -.818, -.565) + .035 * arc + breath - .60 * event.equipProgress,
            Mth.lerp(progress, -.663, -.70) - .025 * arc
        )
        pose.mulPose(Quaternionf(loweredArm).slerp(raisedArm, progress.toFloat()))
        // Rotate the arm around its shoulder, then use the same animated part for the device.
        pose.translate(-5.0 / 16, -2.0 / 16, 0.0)
        renderer.renderLeftHand(pose, event.multiBufferSource, event.packedLight, player)
        renderer.model.leftArm.translateAndRotate(pose)
        drawOnForearm(pose, event.multiBufferSource, event.packedLight)
        pose.popPose()
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun thirdPersonPose(event: RenderPlayerEvent.Pre) {
        val player = event.entity
        if (!DirectionalShield.usingByHand(player)) return
        val model = event.renderer.model
        // Use the vanilla blocking pose without activating vanilla damage blocking.
        model.leftArmPose = HumanoidModel.ArmPose.BLOCK
        val rightHand = if (player.mainArm == HumanoidArm.RIGHT) player.mainHandItem else player.offhandItem
        if (rightHand.item is DirectionalShieldItem) model.rightArmPose = HumanoidModel.ArmPose.EMPTY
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

    private fun raised(player: Player): Boolean {
        val local = Minecraft.getInstance().player
        if (local == null || local !== player) return DirectionalShield.raised(player)
        if (DirectionalShield.usingByHand(local)) return true
        if (!DirectionalShield.canAim(local)) return false
        return if (local.mainHandItem.item is GunItem) ClientEventHandler.zoom
        else ModList.get().isLoaded("tacz") && TaczDirectionalShield.aiming(local)
    }

    fun visible(player: Player): Boolean {
        val stack = DirectionalShield.equipped(player) ?: return false
        return (raised(player) && DirectionalShield.charge(stack).health(player.level().gameTime) > 0f) ||
            fades.containsKey(player)
    }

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
        val raised = raised(player) && charge.health(tick) > 0f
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
        val worldSurface = DirectionalShield.surface(player, partial)
        // Lift the first-person mesh along the existing shield plane to the player's eye level.
        val surface = if (firstPerson) {
            val elevation = player.getEyePosition(partial).subtract(worldSurface.center).dot(worldSurface.up)
                .coerceIn(0.22, 0.42)
            worldSurface.copy(center = worldSurface.center.add(worldSurface.up.scale(elevation)))
        } else worldSurface
        val impactHeight = surface.center.subtract(worldSurface.center).dot(worldSurface.up).toFloat()
        val hit = charge.impact
        val age = (now - charge.lastHit) / 20.0
        shader.getUniform("EffectMode")?.set(3f)
        shader.getUniform("EffectTime")?.set((now / 20 % 1000).toFloat())
        shader.getUniform("Strength")?.set(strength)
        shader.getUniform("BreakFlash")?.set(if (charge.health(tick) == 0f && age in 0.0..1.0)
            exp(-age * 11).toFloat() else 0f)
        val out = buffers.getBuffer(ShieldRenderTypes.ENERGY)
        shader.getUniform("Hit0")?.set(hit.x.toFloat(), hit.y.toFloat() - impactHeight, 0f, age.toFloat())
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
