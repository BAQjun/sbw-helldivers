package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.api.event.RenderPlayerArmEvent
import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.event.ClientEventHandler
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.BallisticShield
import com.example.sbwhelldiver.item.BallisticShieldItem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.ModList
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.client.event.RenderHandEvent
import net.minecraftforge.client.event.RenderPlayerEvent
import net.minecraftforge.client.event.RenderGuiEvent
import net.minecraftforge.client.event.RenderGuiOverlayEvent
import net.minecraftforge.client.event.ViewportEvent
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay
import org.joml.Quaternionf
import java.util.WeakHashMap

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object BallisticShieldVisual {
    private const val MODEL = "ballistic_shield"
    private const val WINDOW_Y = 8.56 / 16.0
    private var ownLeftArm = false
    private var plainFov = 70.0
    private var lastHandFov = 70.0

    private class Travel {
        private var movingUp = false
        private var start = 0f
        private var changed = -100.0

        fun sample(now: Double, up: Boolean, raiseTicks: Double, lowerTicks: Double): Float {
            if (up != movingUp || now < changed) {
                start = position(now, raiseTicks, lowerTicks)
                changed = now
                movingUp = up
            }
            return position(now, raiseTicks, lowerTicks)
        }

        private fun position(now: Double, raiseTicks: Double, lowerTicks: Double): Float {
            val t = ((now - changed) / (if (movingUp) raiseTicks else lowerTicks)).coerceIn(0.0, 1.0).toFloat()
            // Fast travel followed by a controlled stop.
            val progress = 1f - (1f - t) * (1f - t) * (1f - t)
            return Mth.lerp(progress, start, if (movingUp) 1f else 0f)
        }
    }

    private class Motion {
        val shield = Travel()
        val reload = Travel()
    }

    private val animations = WeakHashMap<AbstractClientPlayer, Motion>()
    private fun motion(player: AbstractClientPlayer) = animations.getOrPut(player, ::Motion)
    private fun now(player: AbstractClientPlayer, partial: Float) = player.level().gameTime + partial.toDouble()

    private fun localAim(player: LocalPlayer): Boolean {
        if (!BallisticShield.canAim(player)) return false
        return if (player.mainHandItem.item is GunItem) ClientEventHandler.zoom
        else ModList.get().isLoaded("tacz") && TaczDirectionalShield.aiming(player)
    }

    private fun raised(player: AbstractClientPlayer): Boolean =
        if (player is LocalPlayer) BallisticShield.usingByHand(player) || localAim(player)
        else BallisticShield.raised(player)

    @JvmStatic
    fun shieldSight(): Boolean {
        val mc = Minecraft.getInstance()
        return mc.options.cameraType.isFirstPerson && mc.player?.let(::localAim) == true
    }

    private fun lift(player: AbstractClientPlayer, partial: Float) =
        motion(player).shield.sample(now(player, partial), raised(player), 5.0, 5.0)

    private fun unfold(lift: Float): Float {
        // Bring the folded shield across first, then snap both panels into place.
        val t = ((lift - .34f) / .66f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    val itemRenderer by lazy {
        val mc = Minecraft.getInstance()
        object : BlockEntityWithoutLevelRenderer(mc.blockEntityRenderDispatcher, mc.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                MachineMesh.drawModelItem(MODEL, pose, buffers, light)
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun hand(event: RenderHandEvent) {
        if (event.itemStack.item is BallisticShieldItem) event.isCanceled = true
        val player = Minecraft.getInstance().player ?: return
        if (event.itemStack.isEmpty && event.hand == InteractionHand.MAIN_HAND &&
            player.mainArm == HumanoidArm.LEFT && BallisticShield.hand(player) != null) event.isCanceled = true
    }

    @SubscribeEvent
    fun superbArm(event: RenderPlayerArmEvent) {
        if (event.arm == HumanoidArm.LEFT && event.transformType.firstPerson() &&
            BallisticShield.withGun(event.localPlayer) && event.isCancelable) event.isCanceled = true
    }

    @JvmStatic
    fun supplantLeftArm(player: AbstractClientPlayer): Boolean =
        !ownLeftArm && BallisticShield.withGun(player) && Minecraft.getInstance().options.cameraType.isFirstPerson

    @JvmStatic
    fun renderHands(player: LocalPlayer, partial: Float, pose: PoseStack,
                    buffers: MultiBufferSource, light: Int) {
        if (BallisticShield.hand(player) == null || player.isInvisible) {
            animations.remove(player)
            return
        }
        val mc = Minecraft.getInstance()
        val renderer = mc.entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return
        val lift = lift(player, partial)
        val deploy = unfold(lift)
        val settle = 4f * lift * (1f - lift)

        // The shield arm remains independent of the weapon's animation and reload tracks.
        pose.pushPose()
        pose.translate(Mth.lerp(lift.toDouble(), -.51, -.37), Mth.lerp(lift.toDouble(), -.79, -.62), -.66)
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(lift, 104f, 83f)))
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(lift, 20f, -56f)))
        pose.translate(-5.0 / 16.0, -2.0 / 16.0, 0.0)
        ownLeftArm = true
        try {
            renderer.renderLeftHand(pose, buffers, light, player)
        } finally {
            ownLeftArm = false
            pose.popPose()
        }

        pose.pushPose()
        val aspect = (mc.window.width.toDouble() / mc.window.height.coerceAtLeast(1)).coerceIn(1.33, 2.34)
        val frameHeight = (2 * .165 * kotlin.math.tan(Math.toRadians(lastHandFov) * .5)).toFloat()
        pose.translate(Mth.lerp(lift, -.58f, 0f), Mth.lerp(lift, -.39f, 0f) - .055f * settle,
            Mth.lerp(lift, -.80f, -.165f))
        pose.mulPose(Axis.YP.rotationDegrees(Mth.lerp(lift, 73f, 0f)))
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(lift, -10f, 0f) + 5f * settle))
        pose.scale(Mth.lerp(lift, 1.16f, frameHeight * aspect.toFloat() * .75f / (2.28f / 16f)),
            Mth.lerp(lift, 1.16f, frameHeight * .49f / (.87f / 16f)),
            Mth.lerp(lift, 1.16f, .32f))
        pose.translate(0.0, -WINDOW_Y * lift, 0.0)
        MachineMesh.draw(MODEL, "extend", deploy, pose, buffers, light)
        pose.popPose()
    }

    @JvmStatic
    fun weaponPose(player: LocalPlayer, partial: Float, pose: PoseStack) {
        if (!BallisticShield.withGun(player)) return
        val stack = player.mainHandItem
        val reloading = if (stack.item is GunItem) GunData.from(stack).reloading()
        else ModList.get().isLoaded("tacz") && TaczDirectionalShield.reloading(player)
        val drop = motion(player).reload.sample(now(player, partial), reloading, 2.5, 5.5)
        val aim = unfold(lift(player, partial))
        pose.translate(.57 * aim, -.34 * aim - 1.9 * drop, -.06 * aim)
        pose.mulPose(Axis.XP.rotationDegrees(16f * drop))
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun keepRightArmFree(event: RenderPlayerEvent.Pre) {
        val player = event.entity
        if (BallisticShield.hand(player) == null) return
        val rightHand = if (player.mainArm == HumanoidArm.RIGHT) player.mainHandItem else player.offhandItem
        if (rightHand.item is BallisticShieldItem) event.renderer.model.rightArmPose = HumanoidModel.ArmPose.EMPTY
    }

    @JvmStatic
    fun thirdPersonArm(player: AbstractClientPlayer, model: PlayerModel<*>, partial: Float) {
        // renderLeftHand reuses PlayerModel with an artificial animation age.
        if (player is LocalPlayer && Minecraft.getInstance().options.cameraType.isFirstPerson) return
        if (BallisticShield.hand(player) == null) {
            animations.remove(player)
            return
        }
        val lift = lift(player, partial)
        val left = model.leftArm
        left.xRot = Mth.lerp(lift, -.12f, -1.32f)
        left.yRot = Mth.lerp(lift, -.10f, -.44f)
        left.zRot = Mth.lerp(lift, -.14f, -.10f)
    }

    class WornLayer(parent: RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) :
        RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
        override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer,
                            swing: Float, amount: Float, partial: Float, age: Float, yaw: Float, pitch: Float) {
            if (player.isInvisible || BallisticShield.hand(player) == null) return
            val lift = lift(player, partial)
            val arm = parentModel.leftArm
            pose.pushPose()
            arm.translateAndRotate(pose)
            pose.translate(.035, .53, -.075)
            pose.mulPose(Quaternionf().rotationZYX(arm.zRot, arm.yRot, arm.xRot).conjugate())
            pose.translate(-.31 * lift, .02, -.08 * lift)
            pose.mulPose(Axis.ZP.rotationDegrees(180f + Mth.lerp(lift, -7f, 0f)))
            pose.mulPose(Axis.YP.rotationDegrees(Mth.lerp(lift, 76f, 0f)))
            pose.scale(1.38f, 1.38f, 1.38f)
            MachineMesh.draw(MODEL, "extend", unfold(lift), pose, buffers, light)
            pose.popPose()
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun initialFov(event: ViewportEvent.ComputeFov) {
        plainFov = event.fov
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun sightFov(event: ViewportEvent.ComputeFov) {
        if (shieldSight()) event.fov = plainFov
        if (!event.usedConfiguredFov()) lastHandFov = event.fov
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun crosshairLayer(event: RenderGuiOverlayEvent.Pre) {
        if (!shieldSight()) return
        val id = event.overlay.id()
        if (id == VanillaGuiOverlay.CROSSHAIR.id() ||
            (id.namespace == "superbwarfare" && (id.path == "cross_hair" || id.path == "crosshair"))) event.isCanceled = true
    }

    @SubscribeEvent
    fun crosshair(event: RenderGuiEvent.Post) {
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui || !shieldSight()) return
        val x = mc.window.guiScaledWidth / 2
        val y = mc.window.guiScaledHeight / 2
        val g = event.guiGraphics
        val white = 0xfff5f5ee.toInt()
        g.fill(x - 4, y, x - 1, y + 1, white)
        g.fill(x + 2, y, x + 5, y + 1, white)
        g.fill(x, y - 4, x + 1, y - 1, white)
        g.fill(x, y + 2, x + 1, y + 5, white)
    }
}
