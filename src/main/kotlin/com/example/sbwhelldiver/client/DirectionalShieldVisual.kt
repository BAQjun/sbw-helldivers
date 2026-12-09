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
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.util.Mth
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.ModList
import net.neoforged.neoforge.client.event.RenderPlayerEvent
import net.neoforged.api.distmarker.Dist
import org.joml.Matrix4f
import java.util.WeakHashMap
import kotlin.math.exp

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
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

    internal fun drawDevice(pose: PoseStack, buffers: MultiBufferSource, light: Int) =
        MachineMesh.draw("directional_shield", "", 0f, pose, buffers, light)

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
        if (event.arm != HumanoidArm.LEFT || !event.transformType.firstPerson()) return
        val carry = BallisticShieldVisual.nativeDirectionalCarry(event.localPlayer)
        if (carry == 0f) return
        val pose = event.stack
        val bone = event.bone
        // Match SBW's arm pivot and facing after the gun's animated hand bone.
        val verticalOffset = if (event.useOldHandRender) 2f else 9f
        val arm = Matrix4f(pose.last().pose())
            .translate((bone.pivotX - 1f) / 16f, (bone.pivotY + verticalOffset) / 16f, bone.pivotZ / 16f)
        if (!event.useOldHandRender) arm.rotateZ(Mth.PI).rotateY(Mth.PI)
        if (DirectionalShieldArmBlend.replaceSuperbArm(event.localPlayer, arm)) {
            event.isCanceled = true
            return
        }
        pose.pushPose()
        pose.translate((bone.pivotX - 1f) / 16f, (bone.pivotY + verticalOffset) / 16f, bone.pivotZ / 16f)
        if (!event.useOldHandRender) {
            pose.mulPose(Axis.ZP.rotationDegrees(180f))
            pose.mulPose(Axis.YP.rotationDegrees(180f))
        }
        drawOnForearm(event.localPlayer, pose, event.currentBuffer, event.packedLightIn, carried = carry)
        pose.popPose()
    }

    @JvmStatic
    fun gunLeftArm(player: Player, arm: ModelPart, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        if (player !is LocalPlayer || player.mainHandItem.item is GunItem) return
        val carry = BallisticShieldVisual.nativeDirectionalCarry(player)
        if (carry == 0f || replacesGunArm(player) && !DirectionalShieldArmBlend.drawsNativeTaczArm(player)) return
        pose.pushPose()
        arm.translateAndRotate(pose)
        drawOnForearm(player, pose, buffers, light, carried = carry)
        pose.popPose()
    }

    internal fun replacesGunArm(player: LocalPlayer): Boolean =
        !player.isInvisible && Minecraft.getInstance().options.cameraType.isFirstPerson &&
            DirectionalShield.canAim(player) &&
            (player.mainHandItem.item is GunItem || ModList.get().isLoaded("tacz"))

    internal fun reloadArmPhase(player: LocalPlayer, partial: Float): DirectionalShieldArmBlend.ReloadPhase {
        val gun = player.mainHandItem
        if (gun.item is GunItem) return SuperbShieldReload.phase(gun, partial)
        if (ModList.get().isLoaded("tacz")) return TaczDirectionalShield.reloadArmPhase(player)
        return DirectionalShieldArmBlend.ReloadPhase.IDLE
    }

    internal fun drawOnForearm(player: AbstractClientPlayer, pose: PoseStack, buffers: MultiBufferSource,
                               light: Int,
                               firstPerson: Boolean = true, carried: Float = 1f) {
        if (carried < 1f) {
            pose.translate(0f, -.30f * (1f - carried), 0f)
            val size = (carried * 3f).coerceAtMost(1f)
            pose.scale(size, size, size)
        }
        pose.translate(.21875, .390625, 0.0)
        val slim = player.skin.model() == PlayerSkin.Model.SLIM
        val emitter = ShieldPoseSettings.get().directionalEmitter(slim, firstPerson)
        pose.translate(emitter.offset.x, emitter.offset.y, emitter.offset.z)
        // The emitter faces local -Z; point it out from the left arm along +X.
        pose.mulPose(Axis.YP.rotationDegrees(-90f))
        pose.mulPose(Axis.ZP.rotationDegrees(180f))
        pose.mulPose(emitter.rotation)
        drawDevice(pose, buffers, light)
    }

    class WornLayer(parent: RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) :
        RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
        override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer,
                            swing: Float, amount: Float, partial: Float, age: Float, yaw: Float, pitch: Float) {
            val carry = ShieldCarryMotion.sample(player, partial) ?: return
            if (!carry.held.directional || carry.carried == 0f) return
            pose.pushPose()
            parentModel.leftArm.translateAndRotate(pose)
            drawOnForearm(player, pose, buffers, light, firstPerson = false, carried = carry.carried)
            pose.popPose()
        }
    }

    internal fun raised(player: Player): Boolean {
        val local = Minecraft.getInstance().player
        if (local == null || local !== player) return DirectionalShield.raised(player)
        if (DirectionalShield.usingByHand(local)) return true
        if (!DirectionalShield.canAim(local)) return false
        if (local.mainHandItem.item is GunItem) {
            return ClientEventHandler.zoom && !DirectionalShield.gunReloading(local)
        }
        return ModList.get().isLoaded("tacz") && TaczDirectionalShield.aiming(local) &&
            TaczDirectionalShield.reloadArmPhase(local) == DirectionalShieldArmBlend.ReloadPhase.IDLE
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
