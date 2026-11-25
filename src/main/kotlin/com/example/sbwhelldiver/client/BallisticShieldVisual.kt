package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.api.event.RenderPlayerArmEvent
import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.event.ClientEventHandler
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.BallisticShield
import com.example.sbwhelldiver.item.BallisticShieldItem
import com.example.sbwhelldiver.item.DirectionalShield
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
import net.minecraft.world.entity.player.Player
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
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.abs

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object BallisticShieldVisual {
    private const val MODEL = "ballistic_shield"
    private const val WINDOW_Y = 8.56 / 16.0
    private const val WORN_SCALE = 1.38f
    private const val IDLE_PITCH = -.12f
    private const val IDLE_YAW = -.10f
    private const val IDLE_ROLL = -.14f
    private const val BLOCK_PITCH = -1.42f
    private const val BLOCK_YAW = .65f
    private const val BLOCK_ROLL = .18f
    private const val INNER_SURFACE = .104f

    // Center of the interior handle in the exported mesh.
    private val grip = Vector3f(.1202f, .2151f, .0864f)
    private val firstPersonArm = Quaternionf()
        .rotationTo(Vector3f(0f, 1f, 0f), Vector3f(.968f, .22f, -.12f).normalize())
        .rotateY(.35f)
    private val firstPersonArmDepth = firstPersonArm.transform(Vector3f(1f, 0f, 0f)).let { side ->
        val wrist = firstPersonArm.transform(Vector3f(0f, 1f, 0f))
        val thickness = firstPersonArm.transform(Vector3f(0f, 0f, 1f))
        .141f * (abs(side.z) + abs(thickness.z)) - .0625f * wrist.z
    }

    private val foldedMount = Quaternionf().rotationZYX(IDLE_ROLL, IDLE_YAW, IDLE_PITCH).conjugate()
        .mul(Axis.ZP.rotationDegrees(173f)).mul(Axis.YP.rotationDegrees(76f))
    private val raisedMount = Quaternionf().rotationZYX(BLOCK_ROLL, BLOCK_YAW, BLOCK_PITCH).conjugate()
        .mul(Axis.ZP.rotationDegrees(180f))
    private val foldedAnchor = Quaternionf().rotationZYX(IDLE_ROLL, IDLE_YAW, IDLE_PITCH).conjugate()
        .transform(Vector3f(0f, .02f, 0f))
        .add(.035f, .53f, -.075f)
        .add(foldedMount.transform(Vector3f(grip).mul(WORN_SCALE)))
    private val raisedClearanceAnchor = Vector3f(.0625f, .53f, 0f)
    // The distal palm near the outer edge is shared by classic and slim arms.
    private val raisedPalmGrip = Vector3f(1.875f / 16f, 9.75f / 16f, 0f)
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

    private fun visible(player: Player): Boolean =
        BallisticShield.canAim(player) ||
            (BallisticShield.hand(player) != null && !DirectionalShield.holdingGun(player))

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

    @JvmStatic
    fun isAimingWithShieldInThirdPerson(): Boolean {
        val mc = Minecraft.getInstance()
        return !mc.options.cameraType.isFirstPerson && mc.player?.let(::localAim) == true
    }

    private fun lift(player: AbstractClientPlayer, partial: Float, up: Boolean = raised(player)) =
        motion(player).shield.sample(now(player, partial), up, 5.0, 5.0)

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
            player.mainArm == HumanoidArm.LEFT && visible(player)) event.isCanceled = true
    }

    @SubscribeEvent
    fun superbArm(event: RenderPlayerArmEvent) {
        if (event.arm == HumanoidArm.LEFT && event.transformType.firstPerson() &&
            (BallisticShield.canAim(event.localPlayer) || DirectionalShieldVisual.replacesGunArm(event.localPlayer)) && event.isCancelable) {
            event.isCanceled = true
        }
    }

    @JvmStatic
    fun supplantLeftArm(player: AbstractClientPlayer): Boolean =
        !ownLeftArm && Minecraft.getInstance().options.cameraType.isFirstPerson &&
            (BallisticShield.canAim(player) || (player is LocalPlayer && DirectionalShieldVisual.replacesGunArm(player)))

    @JvmStatic
    fun renderHands(player: LocalPlayer, partial: Float, pose: PoseStack,
                    buffers: MultiBufferSource, light: Int): Boolean {
        val directional = DirectionalShieldVisual.replacesGunArm(player)
        if (player.isInvisible || (!directional && !visible(player))) {
            animations.remove(player)
            return false
        }
        val mc = Minecraft.getInstance()
        val renderer = mc.entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return false
        val up = if (directional) DirectionalShieldVisual.raised(player) else raised(player)
        val lift = lift(player, partial, up)
        val settle = 4f * lift * (1f - lift)

        val aspect = (mc.window.width.toDouble() / mc.window.height.coerceAtLeast(1)).coerceIn(1.33, 2.34)
        val frameHeight = (2 * .165 * kotlin.math.tan(Math.toRadians(lastHandFov) * .5)).toFloat()
        val x = Mth.lerp(lift, -.46f, 0f)
        val y = Mth.lerp(lift, -.55f, 0f) - .055f * settle
        val z = Mth.lerp(lift, -.80f, -.165f)
        val rotation = Axis.YP.rotationDegrees(Mth.lerp(lift, 34f, 0f))
            .mul(Axis.ZP.rotationDegrees(Mth.lerp(lift, -10f, 0f) + 5f * settle))
        val foldedScale = .20f * (1f - lift)
        val scaleX = Mth.lerp(lift, 1.16f, frameHeight * aspect.toFloat() * .75f / (2.28f / 16f)) + foldedScale
        val scaleY = Mth.lerp(lift, 1.16f, frameHeight * .49f / (.87f / 16f)) + foldedScale
        val scaleZ = Mth.lerp(lift, 1.16f, .32f) + foldedScale
        val localGrip = Vector3f(grip).sub(0f, WINDOW_Y.toFloat() * lift, 0f)
        // Scale the folded shield around the grip so the hand stays where it was.
        val position = Vector3f(x, y, z).sub(rotation.transform(Vector3f(localGrip).mul(foldedScale)))
        val armScale = Mth.lerp(lift, .94f, .62f)
        // The folded pose brings the palm into the handle while the raised pose
        // gives the forearm more clearance from the shield.
        val palmDepth = Mth.lerp(lift, .068f, (INNER_SURFACE - grip.z) * scaleZ + firstPersonArmDepth * armScale)
        val palm = rotation.transform(localGrip.mul(scaleX, scaleY, scaleZ)
            .add(0f, 0f, palmDepth)).add(position)

        pose.pushPose()
        pose.translate(palm.x, palm.y, palm.z)
        pose.mulPose(Quaternionf(rotation).mul(firstPersonArm))
        pose.scale(armScale, armScale, armScale)
        pose.translate(-6.0 / 16.0, -11.0 / 16.0, 0.0)
        ownLeftArm = true
        try {
            renderer.renderLeftHand(pose, buffers, light, player)
            if (directional) {
                renderer.model.leftArm.translateAndRotate(pose)
                DirectionalShieldVisual.drawOnForearm(pose, buffers, light)
            }
        } finally {
            ownLeftArm = false
            pose.popPose()
        }
        if (directional) return true

        pose.pushPose()
        pose.translate(position.x, position.y, position.z)
        pose.mulPose(rotation)
        pose.scale(scaleX, scaleY, scaleZ)
        pose.translate(0.0, -WINDOW_Y * lift, 0.0)
        MachineMesh.draw(MODEL, "extend", unfold(lift), pose, buffers, light)
        pose.popPose()
        return true
    }

    @JvmStatic
    fun weaponPose(player: LocalPlayer, partial: Float, pose: PoseStack) {
        if (!BallisticShield.canAim(player)) return
        val stack = player.mainHandItem
        val reloading = if (stack.item is GunItem) GunData.from(stack).reloading()
        else ModList.get().isLoaded("tacz") && TaczDirectionalShield.reloading(player)
        val drop = motion(player).reload.sample(now(player, partial), reloading, 10.0, 5.5)
        val aim = unfold(lift(player, partial))
        pose.translate(.57 * aim, -.34 * aim - 1.9 * drop, -.06 * aim)
        pose.mulPose(Axis.XP.rotationDegrees(16f * drop))
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun keepRightArmFree(event: RenderPlayerEvent.Pre) {
        val player = event.entity
        if (!visible(player)) return
        val rightHand = if (player.mainArm == HumanoidArm.RIGHT) player.mainHandItem else player.offhandItem
        if (rightHand.item is BallisticShieldItem) event.renderer.model.rightArmPose = HumanoidModel.ArmPose.EMPTY
    }

    @JvmStatic
    fun thirdPersonArm(player: AbstractClientPlayer, model: PlayerModel<*>, partial: Float) {
        // renderLeftHand reuses PlayerModel with an artificial animation age.
        if (player is LocalPlayer && Minecraft.getInstance().options.cameraType.isFirstPerson) return
        if (!visible(player)) {
            animations.remove(player)
            return
        }
        val lift = lift(player, partial)
        val left = model.leftArm
        left.xRot = Mth.lerp(lift, IDLE_PITCH, BLOCK_PITCH)
        left.yRot = Mth.lerp(lift, IDLE_YAW, BLOCK_YAW)
        left.zRot = Mth.lerp(lift, IDLE_ROLL, BLOCK_ROLL)
        model.leftSleeve.copyFrom(left)
    }

    class WornLayer(parent: RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) :
        RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
        override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer,
                            swing: Float, amount: Float, partial: Float, age: Float, yaw: Float, pitch: Float) {
            if (player.isInvisible) return
            if (BallisticShield.onBack(player) != null) {
                pose.pushPose()
                parentModel.body.translateAndRotate(pose)
                pose.translate(0.0, .28, if (BallisticShield.usesOuterMount(player)) .48 else .31)
                pose.mulPose(Axis.XP.rotationDegrees(180f))
                // Center the asymmetric folded panels on the shoulder blades.
                pose.translate(0.0, -.063, 0.0)
                MachineMesh.draw(MODEL, "extend", 0f, pose, buffers, light)
                pose.popPose()
                return
            }
            if (!visible(player)) return
            val lift = lift(player, partial)
            val arm = parentModel.leftArm
            pose.pushPose()
            arm.translateAndRotate(pose)
            val mount = Quaternionf(foldedMount).slerp(raisedMount, lift)
            val normal = mount.transform(Vector3f(0f, 0f, 1f))
            val anchor = Vector3f(foldedAnchor).lerp(raisedClearanceAnchor, lift)
            // Project the arm and sleeve onto the shield normal so the plate stays outside
            // the forearm even between the two endpoint poses.
            val armCenter = Vector3f(.0625f, .25f, 0f)
            val armDepth = .16f * (abs(normal.x) + abs(normal.z)) + .41f * abs(normal.y)
            val limit = armCenter.dot(normal) - armDepth - (INNER_SURFACE - grip.z) * WORN_SCALE
            anchor.fma(-lift * maxOf(0f, anchor.dot(normal) - limit), normal)
            // Keep clearance while the shield is moving across the forearm, then seat the grip in the palm.
            val seat = ((lift - .72f) / .28f).coerceIn(0f, 1f)
            anchor.lerp(raisedPalmGrip, seat * seat * (3f - 2f * seat))
            pose.translate(anchor.x, anchor.y, anchor.z)
            pose.mulPose(mount)
            pose.scale(WORN_SCALE, WORN_SCALE, WORN_SCALE)
            pose.translate(-grip.x, -grip.y, -grip.z)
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
