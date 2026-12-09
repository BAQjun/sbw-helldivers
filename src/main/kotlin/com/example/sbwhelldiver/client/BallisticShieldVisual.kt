package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.api.event.RenderPlayerArmEvent
import com.atsuishio.superbwarfare.data.gun.toGunData
import com.atsuishio.superbwarfare.event.ClientEventHandler
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.item.BallisticShield
import com.example.sbwhelldiver.item.BallisticShieldItem
import com.example.sbwhelldiver.item.DirectionalShield
import com.example.sbwhelldiver.item.DirectionalShieldItem
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.player.PlayerModelPart
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.ModList
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RenderHandEvent
import net.neoforged.neoforge.client.event.RenderPlayerEvent
import net.neoforged.neoforge.client.event.RenderGuiEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tan

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object BallisticShieldVisual {
    private const val MODEL = "ballistic_shield"
    private const val WINDOW_Y = 8.56 / 16.0
    private const val WORN_SCALE = 1.38f
    private const val INNER_SURFACE = .104f

    internal fun drawRackItem(pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        // Undo the item renderer's half-block offset and clear the rack backing plate.
        pose.translate(-.5, -.5, -.5 - .035)
        MachineMesh.drawModelItem(MODEL, pose, buffers, light)
    }

    // Center of the interior handle in the exported mesh.
    private val grip = Vector3f(.1202f, .2151f, .0864f)
    private val raisedClearanceAnchor = Vector3f(.0625f, .53f, 0f)
    private const val PREVIEW_FOV = 70.0
    private val handPose = PoseStack()
    private val projectionCorrection = Matrix4f()
    private var shieldCarry: ShieldCarryMotion.Sample? = null
    internal var ballisticInspect: TaczShieldInspect.BallisticPose? = null
        private set
    private val handCarry get() = shieldCarry?.takeIf { it.mount == ShieldCarryMotion.Mount.HAND }
    private var plainFov = 70.0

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
        val directional = Travel()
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
        else ModList.get().isLoaded("tacz") && !TaczShieldInspect.ballistic(player) && TaczDirectionalShield.aiming(player)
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
    fun blocksTaczAds(): Boolean {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false
        return mc.options.cameraType.isFirstPerson && !player.isInvisible &&
            player.mainHandItem.item !is GunItem && BallisticShield.canAim(player)
    }

    internal fun directionalInspect(player: LocalPlayer): Boolean =
        ModList.get().isLoaded("tacz") && TaczShieldInspect.directional(player)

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

    private val sprintRamps = WeakHashMap<AbstractClientPlayer, Eased>()

    /** Raw sprint weight: 0 standing still, 1 at full sprint speed. */
    private fun sprintTarget(player: AbstractClientPlayer, partial: Float): Float {
        if (!player.isSprinting || player.isUsingItem) return 0f
        val speed = player.walkAnimation.speed(partial).coerceIn(0f, 1f)
        return speed * speed * (3f - 2f * speed)
    }

    private fun directionalLift(player: AbstractClientPlayer, partial: Float, aiming: Boolean): Float =
        motion(player).directional.sample(now(player, partial), aiming, 3.0, 3.0)

    /** Smoothed sprint weight; starting or stopping a run blends over half a second. */
    private fun sprint(player: AbstractClientPlayer, partial: Float): Float =
        sprintRamps.getOrPut(player, ::Eased).sample(now(player, partial), sprintTarget(player, partial), 10.0)

    val itemRenderer by lazy {
        val mc = Minecraft.getInstance()
        object : BlockEntityWithoutLevelRenderer(mc.blockEntityRenderDispatcher, mc.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                MachineMesh.drawModelItem(MODEL, pose, buffers, light)
            }
        }
    }

    @JvmStatic
    fun beginHands(player: LocalPlayer, partial: Float, pose: PoseStack) {
        shieldCarry = ShieldCarryMotion.sample(player, partial)
        ballisticInspect = if (handCarry?.held?.directional == false && ModList.get().isLoaded("tacz")) {
            TaczShieldInspect.pose(player, partial)
        } else null
        if (handCarry == null) return

        // Keep the vanilla hand sway, independent of the gun's camera animation.
        handPose.last().pose().set(pose.last().pose())
        handPose.last().normal().set(pose.last().normal())
        val pitch = player.getViewXRot(partial) - Mth.lerp(partial, player.xBobO, player.xBob)
        val yaw = player.getViewYRot(partial) - Mth.lerp(partial, player.yBobO, player.yBob)
        handPose.mulPose(Axis.XP.rotationDegrees(pitch * .1f))
        handPose.mulPose(Axis.YP.rotationDegrees(yaw * .1f))
    }

    @JvmStatic
    fun endHands() {
        shieldCarry = null
        ballisticInspect = null
    }

    @SubscribeEvent
    fun inspectTick(event: net.neoforged.neoforge.client.event.ClientTickEvent.Post) {
        if (ModList.get().isLoaded("tacz")) TaczShieldInspect.tick(Minecraft.getInstance().player)
    }

    internal fun nativeDirectionalCarry(player: LocalPlayer): Float {
        val carry = shieldCarry?.takeIf { it.held.directional } ?: return 0f
        return if (carry.mount == ShieldCarryMotion.Mount.GUN_ARM || blendsDirectionalGunArm(player)) carry.carried else 0f
    }

    internal fun blendsDirectionalGunArm(player: LocalPlayer): Boolean =
        handCarry?.let { it.held.directional && it.ready } == true &&
            DirectionalShieldVisual.replacesGunArm(player)

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun hand(event: RenderHandEvent) {
        val item = event.itemStack.item
        if (item is BallisticShieldItem || item is DirectionalShieldItem) event.isCanceled = true
        val player = Minecraft.getInstance().player ?: return
        if (event.itemStack.isEmpty && event.hand == InteractionHand.MAIN_HAND &&
            player.mainArm == HumanoidArm.LEFT && handCarry != null) event.isCanceled = true
    }

    @SubscribeEvent
    fun superbArm(event: RenderPlayerArmEvent) {
        if (event.arm == HumanoidArm.LEFT && event.transformType.firstPerson() &&
            supplantLeftArm(event.localPlayer)) {
            event.isCanceled = true
        }
    }

    @JvmStatic
    fun supplantLeftArm(player: AbstractClientPlayer): Boolean =
        Minecraft.getInstance().options.cameraType.isFirstPerson &&
            player is LocalPlayer && handCarry != null && ballisticInspect == null && !blendsDirectionalGunArm(player)

    @JvmStatic
    fun renderHands(player: LocalPlayer, partial: Float,
                    buffers: MultiBufferSource, light: Int): Boolean {
        val carry = handCarry ?: return false
        val pose = handPose
        if (carry.carried == 0f) return false
        val directional = carry.held.directional
        val lift = if (directional) directionalLift(player, partial, carry.equipped && DirectionalShieldVisual.raised(player))
        else lift(player, partial, carry.equipped && raised(player))
        val stow = ballisticInspect?.stowed ?: 0f
        val bash = if (directional || stow > 0f) null
        else TaczShieldBash.sample(player, partial.toDouble())
        val blendGunArm = ballisticInspect != null || blendsDirectionalGunArm(player)
        if (blendGunArm && DirectionalShieldArmBlend.useNativeArmOnly(player)) return false

        val mc = Minecraft.getInstance()
        val renderer = mc.entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return false
        // Match the editor's FOV in camera space, even when the gun alters its hand projection.
        val factor = RenderSystem.getProjectionMatrix().m11() * tan(Math.toRadians(PREVIEW_FOV) * .5).toFloat()
        if (factor.isFinite() && factor > 0f && abs(factor - 1f) > .0001f) {
            val view = RenderSystem.getModelViewMatrix()
            val position = pose.last().pose()
            position.set(projectionCorrection.set(view).invert().scale(factor, factor, 1f).mul(view).mul(position))
        }
        val settle = 4f * lift * (1f - lift)
        val profile = ShieldPoseSettings.get()
        val hand = if (directional) profile.directionalGun else profile.ballisticFirst

        val aspect = (mc.window.width.toDouble() / mc.window.height.coerceAtLeast(1)).coerceIn(1.33, 2.34)
        val frameHeight = (2 * .165 * tan(Math.toRadians(PREVIEW_FOV) * .5)).toFloat()
        val stride = ShieldCarryMotion.stride(player, partial)
        val unraised = (1f - lift) * (1f - lift)
        val running = if (directional) 0f else sprint(player, partial) * unraised
        val away = 1f - carry.carried
        val wave = stride.rise * unraised
        val sway = stride.across * unraised
        val reach = 4f * stow * (1f - stow)
        // The main hand lifts from below. The off hand slides in from the left.
        val offset = Vector3f(hand.idlePosition).lerp(hand.raisedPosition, lift)
            .add(if (carry.held.mainHand) -.08f * away else -.42f * away,
                -(if (carry.held.mainHand) .86f else .72f) * away - .04f * carry.arc, .13f * away)
            .add(.023f * sway - .05f * running, .019f * wave - .055f * settle, .05f * running)
            .add(-.57f * stow, .34f * reach - .12f * stow, 1.10f * stow)
        val angles = Vector3f(hand.idleRotation).lerp(hand.raisedRotation, lift)
            .add(20f * away + 2f * wave, if (carry.held.mainHand) 8f * away else -16f * away, 0f)
        angles.add(33f * stow, -62f * stow, -43f * stow)
        bash?.moveFirstPerson(offset, angles, lift)
        val stowRoll = if (carry.held.mainHand) -12f * away else -27f * away
        val rotation = ShieldPoseSettings.rotation(angles, 5f * settle + 3f * sway + stowRoll)

        val foldedScale = .20f * (1f - lift)
        val scaleX = Mth.lerp(lift, 1.16f, frameHeight * aspect.toFloat() * .75f / (2.28f / 16f)) + foldedScale
        val scaleY = Mth.lerp(lift, 1.16f, frameHeight * .49f / (.87f / 16f)) + foldedScale
        val scaleZ = Mth.lerp(lift, 1.16f, .32f) + foldedScale
        val localGrip = Vector3f(grip).sub(0f, WINDOW_Y.toFloat() * lift, 0f)
        // Scale the folded shield around the grip so the hand stays where it was.
        val position = offset.sub(rotation.transform(Vector3f(localGrip).mul(foldedScale)))
        val armScale = Mth.lerp(lift, hand.idleArmScale, hand.raisedArmScale)
        // The folded pose brings the palm into the handle while the raised pose
        // gives the forearm more clearance from the shield.
        val palmDepth = Mth.lerp(lift, .068f, (INNER_SURFACE - grip.z) * scaleZ + hand.armDepth * armScale)
        val palm = rotation.transform(localGrip.mul(scaleX, scaleY, scaleZ)
            .add(0f, 0f, palmDepth)).add(position)

        pose.pushPose()
        pose.translate(palm.x, palm.y, palm.z)
        pose.mulPose(Quaternionf(rotation).mul(hand.armRotation))
        pose.scale(armScale, armScale, armScale)
        pose.translate(hand.armOffset.x, hand.armOffset.y, hand.armOffset.z)
        try {
            if (blendGunArm) DirectionalShieldArmBlend.apply(player, pose, renderer.model.leftArm)
            drawCarrierArm(player, renderer, pose, buffers, light)
            if (directional) {
                val pivot = renderer.model.leftArm.initialPose
                pose.translate(pivot.x / 16f, pivot.y / 16f, pivot.z / 16f)
                DirectionalShieldVisual.drawOnForearm(player, pose, buffers, light)
            }
        } finally {
            pose.popPose()
        }
        if (directional || stow == 1f) return true

        pose.pushPose()
        pose.translate(position.x, position.y, position.z)
        pose.mulPose(rotation)
        pose.scale(scaleX, scaleY, scaleZ)
        pose.translate(0.0, -WINDOW_Y * lift, 0.0)
        MachineMesh.draw(MODEL, "extend", unfold(lift), pose, buffers, light)
        pose.popPose()
        return true
    }

    private fun drawCarrierArm(player: LocalPlayer, renderer: PlayerRenderer, pose: PoseStack,
                               buffers: MultiBufferSource, light: Int) {
        val model = renderer.model
        val texture = renderer.getTextureLocation(player)
        drawCarrierPart(model.leftArm, pose, buffers.getBuffer(RenderType.entitySolid(texture)), light)
        if (player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE)) {
            drawCarrierPart(model.leftSleeve, pose, buffers.getBuffer(RenderType.entityTranslucent(texture)), light)
        }
    }

    private fun drawCarrierPart(part: ModelPart, pose: PoseStack, vertices: VertexConsumer, light: Int) {
        val original = part.storePose()
        val scaleX = part.xScale
        val scaleY = part.yScale
        val scaleZ = part.zScale
        val visible = part.visible
        try {
            // Don't call PlayerRenderer#renderLeftHand, which runs the gun mods' arm poses again.
            part.resetPose()
            part.visible = true
            part.render(pose, vertices, light, OverlayTexture.NO_OVERLAY)
        } finally {
            part.loadPose(original)
            part.xScale = scaleX
            part.yScale = scaleY
            part.zScale = scaleZ
            part.visible = visible
        }
    }

    @JvmStatic
    fun weaponPose(player: LocalPlayer, partial: Float, pose: PoseStack) {
        if (!BallisticShield.canAim(player)) return
        val stack = player.mainHandItem
        val reloading = if (stack.item is GunItem) requireNotNull(stack.toGunData()).reloading()
        else ModList.get().isLoaded("tacz") && TaczDirectionalShield.reloading(player)
        val drop = motion(player).reload.sample(now(player, partial), reloading, 10.0, 5.5)
        val aim = unfold(lift(player, partial))
        pose.translate(.57 * aim, -.34 * aim - 1.9 * drop, -.06 * aim)
        pose.mulPose(Axis.XP.rotationDegrees(16f * drop))
        val bash = TaczShieldBash.sample(player, partial.toDouble()) ?: return
        pose.translate(.08f * bash.strike, -.14f * bash.strike, .045f * bash.windup)
        pose.mulPose(Axis.XP.rotationDegrees(9f * bash.strike))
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
        // renderLeftHand also uses PlayerModel but does not run a third-person pose.
        if (player is LocalPlayer && Minecraft.getInstance().options.cameraType.isFirstPerson) return
        val carry = ShieldCarryMotion.sample(player, partial) ?: return
        val left = model.leftArm
        val stride = ShieldCarryMotion.stride(player, partial)
        val swing = stride.across * carry.carried
        if (carry.mount == ShieldCarryMotion.Mount.HAND) {
            val profile = ShieldPoseSettings.get()
            val directional = carry.held.directional
            val lift = if (directional) {
                directionalLift(player, partial, carry.equipped && DirectionalShieldVisual.raised(player))
            } else lift(player, partial, carry.equipped && raised(player))
            val idle = if (directional) profile.directionalThird.idleArm else profile.ballisticThird.idleArm
            val raised = if (directional) profile.directionalThird.raisedArm else profile.ballisticThird.raisedArm
            val swingWeight = if (directional) .075f * (1f - .9f * lift) else .18f * (1f - lift)
            val rollWeight = if (directional) .028f * (1f - .9f * lift) else .05f * (1f - lift)
            val pivot = left.initialPose
            left.x = Mth.lerp(carry.carried, left.x, pivot.x)
            left.y = Mth.lerp(carry.carried, left.y, if (player.isCrouching) 5.2f else pivot.y)
            left.z = Mth.lerp(carry.carried, left.z, pivot.z)
            left.xScale = Mth.lerp(carry.carried, left.xScale, 1f)
            left.yScale = Mth.lerp(carry.carried, left.yScale, 1f)
            left.zScale = Mth.lerp(carry.carried, left.zScale, 1f)
            left.xRot = Mth.lerp(carry.carried, left.xRot, Mth.lerp(lift, idle.x, raised.x) + swingWeight * swing) -
                (if (directional) .38f else .47f) * carry.arc
            left.yRot = Mth.lerp(carry.carried, left.yRot, Mth.lerp(lift, idle.y, raised.y))
            left.zRot = Mth.lerp(carry.carried, left.zRot, Mth.lerp(lift, idle.z, raised.z) - rollWeight * swing) -
                (if (directional) .20f else .22f) * carry.arc
            if (!directional) {
                TaczShieldBash.sample(player, partial.toDouble())?.moveThirdPerson(left, lift, carry.carried)
            }
        } else if (carry.held.directional) {
            left.xRot += .075f * swing - .38f * carry.arc
            left.zRot -= .028f * swing + .20f * carry.arc
        } else return
        model.leftSleeve.copyFrom(left)
    }


    class WornLayer(parent: RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) :
        RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
        override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer,
                            swing: Float, amount: Float, partial: Float, age: Float, yaw: Float, pitch: Float) {
            if (player.isInvisible) return
            val carry = ShieldCarryMotion.sample(player, partial)
            val backCarry = carry?.takeIf { !it.held.directional && it.mount == ShieldCarryMotion.Mount.BACK }
            if (backCarry != null || BallisticShield.hand(player) == null && BallisticShield.onBack(player) != null) {
                val worn = backCarry?.carried ?: 1f
                if (worn == 0f) return
                pose.pushPose()
                parentModel.body.translateAndRotate(pose)
                pose.translate(0.0, .28, if (BallisticShield.usesOuterMount(player)) .48 else .31)
                pose.translate(0f, .34f * (1f - worn), .14f * (1f - worn))
                pose.mulPose(Axis.XP.rotationDegrees(180f + 27f * (1f - worn)))
                val size = (worn * 3f).coerceAtMost(1f)
                pose.scale(size, size, size)
                // Center the asymmetric folded panels on the shoulder blades.
                pose.translate(0.0, -.063, 0.0)
                MachineMesh.draw(MODEL, "extend", 0f, pose, buffers, light)
                pose.popPose()
                return
            }
            if (carry == null || carry.held.directional || carry.carried == 0f || carry.mount != ShieldCarryMotion.Mount.HAND) return
            val lift = lift(player, partial, carry.equipped && raised(player))
            val arm = parentModel.leftArm
            pose.pushPose()
            arm.translateAndRotate(pose)
            val worn = ShieldPoseSettings.get().ballisticThird
            val mount = Quaternionf(worn.idleMount).slerp(worn.raisedMount, lift)
            val normal = mount.transform(Vector3f(0f, 0f, 1f))
            val idleArm = worn.idleArm
            val foldedAnchor = Quaternionf().rotationZYX(idleArm.z, idleArm.y, idleArm.x).conjugate()
                .transform(Vector3f(0f, .02f, 0f))
                .add(worn.idleGrip)
                .add(worn.idleMount.transform(Vector3f(grip).mul(WORN_SCALE)))
            val anchor = foldedAnchor.lerp(raisedClearanceAnchor, lift)
            // Project the arm and sleeve onto the shield normal so the plate stays outside
            // the forearm even between the two endpoint poses.
            val armCenter = Vector3f(.0625f, .25f, 0f)
            val armDepth = .16f * (abs(normal.x) + abs(normal.z)) + .41f * abs(normal.y)
            val limit = armCenter.dot(normal) - armDepth - (INNER_SURFACE - grip.z) * WORN_SCALE
            anchor.fma(-lift * maxOf(0f, anchor.dot(normal) - limit), normal)
            // Keep clearance while the shield is moving across the forearm, then seat the grip in the palm.
            val seat = ((lift - .72f) / .28f).coerceIn(0f, 1f)
            anchor.lerp(worn.raisedGrip, seat * seat * (3f - 2f * seat))
            pose.translate(anchor.x, anchor.y, anchor.z)
            pose.mulPose(mount)
            val size = WORN_SCALE * (carry.carried * 3f).coerceAtMost(1f)
            pose.scale(size, size, size)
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
        if (shieldSight() && !blocksTaczAds()) event.fov = plainFov
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun crosshairLayer(event: RenderGuiLayerEvent.Pre) {
        if (!shieldSight()) return
        val id = event.name
        if (id == VanillaGuiLayers.CROSSHAIR ||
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
