package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.event.ClientEventHandler
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.AbstractHellpodEntity.Phase
import com.example.sbwhelldiver.entity.ItemDeliveryHellpodEntity
import com.example.sbwhelldiver.entity.SiloMissileEntity
import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.item.SiloDesignatorItem
import com.example.sbwhelldiver.network.BeaconNetwork
import com.example.sbwhelldiver.network.SiloFirePacket
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.player.PlayerModelPart
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RenderGuiEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector4f
import java.util.IdentityHashMap
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private val glowTexture = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/particle/blast_glow.png")
private val siloGlow = RenderType.entityTranslucentEmissive(glowTexture)
private fun eased(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal object SoloSiloVisual {
    // Normalized height samples from the unpacked extend_stratagem and raise_missile clips.
    private val extendArm = floatArrayOf(0f, 0f, 0f, 0f, .02f, .28f, .67f, .97f, 1f, 1f, 1f)
    private val retractArm = floatArrayOf(1f, 1f, 1f, .66f, .05f, 0f, 0f, 0f, 0f, 0f, 0f)
    private val presentMissile = floatArrayOf(0f, 0f, 0f, 0f, 0f, .01f, .29f, .83f, 1f, 1f, 1f)
    private val raiseMissile = floatArrayOf(0f, 0f, .07f, .43f, .90f, 1f, 1f, 1f, 1f, 1f, 1f)
    // Height differences measured between the source clips' missile_boss and td_arm poses.
    private const val MISSILE_PICKUP_RISE = .65218
    private const val MISSILE_DEPLOY_RISE = .30000
    private const val ARM_TRAVEL = 1.42608f
    private val controllerSupport = setOf("td_arm", "td_cradle")

    private fun sample(track: FloatArray, t: Float): Float {
        val frame = t.coerceIn(0f, 1f) * track.lastIndex
        val index = frame.toInt().coerceAtMost(track.lastIndex - 1)
        val start = track[index]
        val end = track[index + 1]
        val blend = frame - index
        val squared = blend * blend
        val cubed = squared * blend
        // Match the incoming and outgoing speeds while preserving the source clip's holds.
        val startSpeed = tangent(track, index)
        val endSpeed = tangent(track, index + 1)
        return Mth.lerp(3f * squared - 2f * cubed, start, end) +
            (cubed - 2f * squared + blend) * startSpeed + (cubed - squared) * endSpeed
    }

    private fun tangent(track: FloatArray, index: Int): Float {
        if (index == 0 || index == track.lastIndex) return 0f
        val before = track[index] - track[index - 1]
        val after = track[index + 1] - track[index]
        return if (before * after > 0f) 2f * before * after / (before + after) else 0f
    }

    fun irisClosure(pod: ItemDeliveryHellpodEntity, partial: Float): Float {
        val start = ItemDeliveryHellpodEntity.SILO_IRIS_START_TICK
        val end = ItemDeliveryHellpodEntity.SILO_IRIS_CLOSE_TICK
        return ((pod.siloPhaseAge(partial) - start) / (end - start)).coerceIn(0f, 1f)
    }

    fun drawPayload(pod: ItemDeliveryHellpodEntity, partial: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val now = pod.level().gameTime
        val age = pod.siloPhaseAge(partial)
        val raiseTime = ((now - pod.siloTakenAt).toFloat() + partial) / ItemDeliveryHellpodEntity.SILO_RAISE_TICKS
        val (lid, arm) = when (pod.phase) {
            Phase.IMPACT -> 0f to 0f
            Phase.DEPLOYING -> eased((age - 7f) / 10f) to sample(extendArm, age / ItemDeliveryHellpodEntity.SILO_OPEN_TICKS)
            Phase.ACTIVE -> 1f to if (pod.siloControllerTaken) sample(retractArm, raiseTime) else 1f
            Phase.RETRACTING -> 1f - eased(age / ItemDeliveryHellpodEntity.SILO_LID_CLOSE_TICKS) to 0f
            Phase.SPENT, Phase.DONE -> 0f to 0f
            else -> return
        }
        val armDrop = (arm - 1f) * ARM_TRAVEL
        pose.pushPose()
        pose.translate(0.0, ItemDeliveryHellpodEntity.SILO_MOUNT_Y, 0.0)
        MachineMesh.draw("solo_silo", "lid", lid, pose, buffers, light,
            nodeYOffsets = mapOf("td_arm" to armDrop, "td_cradle" to armDrop),
            hiddenNodeNames = if (arm > 0f) emptySet() else controllerSupport)
        if (!pod.siloControllerTaken && arm > 0f) {
            pose.pushPose()
            pose.translate(0.0, 21.25 / 16.0 + armDrop, -6.96 / 16.0)
            MachineMesh.draw("silo_designator", "", 0f, pose, buffers, light)
            pose.popPose()
        }
        if (!pod.siloFired && (pod.phase == Phase.DEPLOYING || pod.phase == Phase.ACTIVE)) {
            val drop = when {
                pod.phase == Phase.DEPLOYING ->
                    MISSILE_PICKUP_RISE + (1f - sample(presentMissile, age / ItemDeliveryHellpodEntity.SILO_OPEN_TICKS)) * MISSILE_DEPLOY_RISE
                pod.siloControllerTaken -> (1f - sample(raiseMissile, raiseTime)) * MISSILE_PICKUP_RISE
                else -> MISSILE_PICKUP_RISE
            }
            pose.pushPose()
            pose.translate(0.0, ItemDeliveryHellpodEntity.SILO_MISSILE_Y - drop, 0.0)
            MachineMesh.draw("solo_silo_missile", "", 0f, pose, buffers, light)
            pose.popPose()
        }
        pose.popPose()
    }
}

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object SiloDesignatorVisual {
    private var lastPlayer: Player? = null
    private var wasHoldingDesignator = false
    private var aiming = false
    private var equip = 0f
    private var previousEquip = 0f
    private var kick = 0f
    private var previousKick = 0f
    private var sprint = 0f
    private var previousSprint = 0f
    private var lastShot: UUID? = null
    private val missiles = LinkedHashSet<SiloMissileEntity>()
    private const val SCOPE_RETICLE_THRESHOLD = .72f
    private const val SCOPE_OPEN_THRESHOLD = .88f
    private const val SCOPE_FRONT_X = -.1534375f
    private const val SCOPE_REAR_X = .0949375f
    private const val SCOPE_HEIGHT = .181735f
    private const val SCOPE_RECEIVER_DEPTH = .165f
    private const val SCOPE_RIM_DEPTH = .080f
    private const val SCOPE_ADS_DEPTH_SCALE = .24f
    private const val SCOPE_ADS_MAX_SCALED_DEPTH = .214f
    private const val SCOPE_INNER_RADIUS = .0276f
    private const val SCOPE_OPENING_HEIGHT = .64f
    private const val SCOPE_RETICLE_SIZE = .029f
    private val laserSounds = IdentityHashMap<Player, DesignatorLaserAudio>()
    private val scopeReticle = ResourceLocation.fromNamespaceAndPath("superbwarfare", "textures/crosshair/sbw_helldiver_silo_designator.png")
    private val lens = setOf("scope_glass")
    private val scopedInterior = lens + setOf("scope_shell", "scope_front_rim")
    private val trace = RenderType.entityTranslucentEmissive(BeaconModel.WHITE)
    private val muzzle = Vector3f(-.1831f, .06545f, 0f)
    private var scopeFrame: ScopeFrame? = null
    private data class ScopeFrame(val player: Player, val x: Float, val y: Float, val diameter: Float, val alpha: Float)
    private var localLaserFrame: LocalLaserFrame? = null
    private data class LocalLaserFrame(val player: Player, val hit: HitResult, val screenX: Float, val screenY: Float)

    @SubscribeEvent
    fun trackMissile(event: EntityJoinLevelEvent) {
        if (!event.level.isClientSide) return
        val missile = event.entity as? SiloMissileEntity ?: return
        if (missiles.add(missile)) Minecraft.getInstance().soundManager.play(MissileFlightSound(missile))
    }

    @SubscribeEvent
    fun tick(event: ClientTickEvent.Post) {
        val minecraft = Minecraft.getInstance()
        missiles.removeIf { it.isRemoved || it.level() !== minecraft.level }
        val player = minecraft.player
        if (player !== lastPlayer) {
            lastPlayer = player
            wasHoldingDesignator = false
            aiming = false
            equip = 0f
            kick = 0f
            lastShot = null
        }
        val holdingDesignator = player != null && player.isAlive && player.mainHandItem.item is SiloDesignatorItem
        val active = holdingDesignator && minecraft.screen == null
        // SBW dispatches normal trigger releases. A menu can intercept that key-up event.
        if (wasHoldingDesignator && holdingDesignator && !active) {
            BeaconNetwork.CHANNEL.sendToServer(SiloFirePacket(false))
        }
        wasHoldingDesignator = active
        if (!active) {
            equip = 0f
            kick = 0f
            sprint = 0f
        }
        val profile = ShieldPoseSettings.get().silo
        val shot = if (active) player?.let { SiloDesignatorItem.missileId(it.mainHandItem) } else null
        previousEquip = equip
        previousKick = kick
        previousSprint = sprint
        if (active) equip = (equip + .05f / profile.drawDuration).coerceAtMost(1f)
        val looking = active && ClientEventHandler.zoom
        if (active) {
            val running = player?.isSprinting == true && !looking && shot == null
            val stride = .05f / profile.sprintDuration
            sprint = (sprint + if (running) stride else -stride).coerceIn(0f, 1f)
        }
        if (looking != aiming && active && minecraft.options.cameraType.isFirstPerson) {
            val cue = if (looking) "sfx_solo_silo_aim_in" else "sfx_solo_silo_aim_out"
            minecraft.soundManager.play(SimpleSoundInstance.forUI(ModSounds.EVENTS.getValue(cue).get(), 1f))
        }
        aiming = looking
        if (active) {
            kick = if (shot != null && shot != lastShot) 1f else (kick - .05f / profile.recoilDuration).coerceAtLeast(0f)
        }
        lastShot = shot
        updateLaserSounds(minecraft)
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun input(event: InputEvent.InteractionKeyMappingTriggered) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        if (player.mainHandItem.item is SiloDesignatorItem) return
        if (!event.isUseItem || event.hand != InteractionHand.MAIN_HAND) return
        val level = minecraft.level ?: return
        val pod = level.getEntitiesOfClass(ItemDeliveryHellpodEntity::class.java, player.boundingBox.inflate(8.0))
            .mapNotNull { candidate -> candidate.siloPickupDistance(player)?.let { candidate to it } }
            .minByOrNull { it.second }?.first ?: return
        val hit = minecraft.hitResult
        if (hit != null && hit.type == net.minecraft.world.phys.HitResult.Type.ENTITY &&
            player.eyePosition.distanceToSqr(hit.location) < (pod.siloPickupDistance(player) ?: return)) return
        minecraft.gameMode?.interact(player, pod, InteractionHand.MAIN_HAND)
        player.swing(InteractionHand.MAIN_HAND)
        event.isCanceled = true
        event.setSwingHand(false)
    }

    private fun aimAmount(): Float = com.atsuishio.superbwarfare.client.animation.AnimationCurves.EASE_IN_OUT_QUINT.apply(ClientEventHandler.zoomTime.coerceIn(0.0, 1.0)).toFloat()

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun hands(event: RenderHandEvent) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        if (player.mainHandItem.item !is SiloDesignatorItem || !minecraft.options.cameraType.isFirstPerson) return
        event.isCanceled = true
        if (event.hand != InteractionHand.MAIN_HAND) return
        val renderer = minecraft.entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return
        if (!ShaderPackCompat.shadowPass()) scopeFrame = null
        val part = event.partialTick
        val aimAmount = aimAmount()
        val equipAmount = eased(Mth.lerp(part, previousEquip, equip))
        val recoil = Mth.lerp(part, previousKick, kick)
        val sprintAmount = eased(Mth.lerp(part, previousSprint, sprint)) * equipAmount
        val settle = sin(equipAmount * Math.PI) * (1.0 - equipAmount)
        val sign = if (player.mainArm == HumanoidArm.RIGHT) 1f else -1f
        val profile = ShieldPoseSettings.get().silo
        val draw = 1f - equipAmount
        val whole = profile.sample(aimAmount, draw, recoil, sprintAmount, ShieldPoseSettings.SiloAction::whole)
        whole.position.y += (settle * .06).toFloat()
        val device = profile.sample(aimAmount, draw, recoil, sprintAmount, ShieldPoseSettings.SiloAction::device, profile.deviceGrip)
        val pose = event.poseStack
        val buffers = event.multiBufferSource
        val light = event.packedLight
        pose.pushPose()
        val view = Matrix4f(RenderSystem.getModelViewMatrix())
        val stride = (player.walkDist + (player.walkDist - player.walkDistO) * part) * Mth.PI
        val motion = Mth.lerp(part, player.oBob, player.bob) * Mth.lerp(aimAmount, 1f, .025f)
        val side = Mth.sin(stride) * motion
        val rise = Mth.cos(stride * 2f) * motion
        val roll = side * Mth.lerp(sprintAmount, .14f, .18f)
        val cameraMotion = Matrix4f()
            .translation(side * Mth.lerp(sprintAmount, .12f, .15f), rise * Mth.lerp(sprintAmount, .075f, .10f), 0f)
            .rotateZ(roll)
        val alignment = eased((aimAmount - .6f) / .4f)
        val aimDepthScale = minOf(SCOPE_ADS_DEPTH_SCALE, SCOPE_ADS_MAX_SCALED_DEPTH / profile.scale)
        val depthScale = Mth.lerp(alignment, 1f, aimDepthScale)
        if (alignment > 0f) {
            pose.pushPose()
            applySiloTransform(pose, whole, sign)
            pose.scale(profile.scale, profile.scale, profile.scale)
            applySiloTransform(pose, device, sign)
            pose.mulPose(Axis.YN.rotationDegrees(90f))
            val optic = Matrix4f(view).mul(pose.last().pose())
            pose.popPose()

            val rear = optic.transformPosition(Vector3f(SCOPE_REAR_X, SCOPE_HEIGHT, 0f))
            val front = optic.transformPosition(Vector3f(SCOPE_FRONT_X, SCOPE_HEIGHT, 0f))
            val axis = Vector3f(front).sub(rear).normalize()
            val rotation = Quaternionf().slerp(Quaternionf().rotationTo(axis, Vector3f(0f, 0f, -1f)), alignment)
            val center = Vector3f(front).lerp(Vector3f(0f, 0f, -SCOPE_RECEIVER_DEPTH), alignment)
            // Keep the near end of the receiver and both hands in front of the camera.
            cameraMotion.translate(center)
                .scale(1f, 1f, depthScale)
                .rotate(rotation)
                .translate(-front.x, -front.y, -front.z)
        }
        // The hand stack and the render system's model-view matrix are both applied to the draw.
        val handCorrection = Matrix4f(view).invert().mul(cameraMotion).mul(view)
        pose.last().pose().mulLocal(handCorrection)
        pose.last().normal().mulLocal(Matrix3f(handCorrection).invert().transpose())
        applySiloTransform(pose, whole, sign)
        pose.scale(profile.scale, profile.scale, profile.scale)
        val texture = renderer.getTextureLocation(player)
        for (primary in listOf(true, false)) {
            val left = primary == (sign < 0)
            val arm = if (left) renderer.model.leftArm else renderer.model.rightArm
            val sleeve = if (left) renderer.model.leftSleeve else renderer.model.rightSleeve
            val sleevePart = if (left) PlayerModelPart.LEFT_SLEEVE else PlayerModelPart.RIGHT_SLEEVE
            pose.pushPose()
            val hand = if (primary) {
                profile.sample(aimAmount, draw, recoil, sprintAmount, ShieldPoseSettings.SiloAction::main, profile.mainGrip)
            } else {
                profile.sample(aimAmount, draw, recoil, sprintAmount, ShieldPoseSettings.SiloAction::support, profile.supportGrip)
            }
            applySiloTransform(pose, hand, sign)
            pose.translate(if (left) -.0625 else .0625, -.5625, 0.0)
            C4Visual.drawArmPart(arm, pose, buffers, RenderType.entitySolid(texture), light)
            if (player.isModelPartShown(sleevePart)) {
                C4Visual.drawArmPart(sleeve, pose, buffers, RenderType.entityTranslucent(texture), light)
            }
            pose.popPose()
        }
        applySiloTransform(pose, device, sign)
        pose.mulPose(Axis.YN.rotationDegrees(90f))
        val openScope = aimAmount >= SCOPE_OPEN_THRESHOLD
        val hiddenScopeParts = when {
            openScope -> scopedInterior
            aimAmount >= SCOPE_RETICLE_THRESHOLD -> lens
            else -> emptySet()
        }
        MachineMesh.draw("silo_designator", "", 0f, pose, buffers, light, hiddenNodeNames = hiddenScopeParts)
        if (aimAmount >= SCOPE_RETICLE_THRESHOLD) {
            pose.pushPose()
            if (openScope) {
                val focal = RenderSystem.getProjectionMatrix().m11().takeIf { it.isFinite() && it > 0f } ?: 1.428148f
                val openAmount = eased((aimAmount - SCOPE_OPEN_THRESHOLD) / (1f - SCOPE_OPEN_THRESHOLD))
                val opticalScale = SCOPE_OPENING_HEIGHT * SCOPE_RIM_DEPTH / (focal * profile.scale * SCOPE_INNER_RADIUS)
                val scale = Mth.lerp(openAmount, 1f, opticalScale)
                // Offset the rim and reticle together so the front rim occludes the receiver.
                val shift = openAmount * (SCOPE_RECEIVER_DEPTH - SCOPE_RIM_DEPTH) / (profile.scale * depthScale)
                pose.translate(shift.toDouble(), SCOPE_HEIGHT.toDouble(), 0.0)
                pose.scale(1f, scale, scale)
                pose.translate(0.0, -SCOPE_HEIGHT.toDouble(), 0.0)
                MachineMesh.drawNode("silo_designator", "scope_front_rim", pose, buffers, light)
            }
            captureScopeReticle(player, view, pose, aimAmount)
            pose.popPose()
        }
        drawHeldLaser(player, view, pose, buffers)
        pose.popPose()
    }

    private fun applySiloTransform(pose: PoseStack, transform: ShieldPoseSettings.SiloTransform, sign: Float) {
        val p = transform.position
        val r = transform.rotation
        pose.translate(sign * p.x, p.y, p.z)
        pose.mulPose(Axis.YP.rotationDegrees(sign * r.y))
        pose.mulPose(Axis.XP.rotationDegrees(r.x))
        pose.mulPose(Axis.ZP.rotationDegrees(sign * r.z))
    }

    private fun captureScopeReticle(player: Player, view: Matrix4f, pose: PoseStack, aim: Float) {
        if (ShaderPackCompat.shadowPass()) return
        val projection = Matrix4f(RenderSystem.getProjectionMatrix()).mul(view).mul(pose.last().pose())
        val center = projection.transform(Vector4f(SCOPE_FRONT_X + .005f, SCOPE_HEIGHT, 0f, 1f))
        val upper = projection.transform(Vector4f(SCOPE_FRONT_X + .005f, SCOPE_HEIGHT + SCOPE_RETICLE_SIZE / 2, 0f, 1f))
        val lower = projection.transform(Vector4f(SCOPE_FRONT_X + .005f, SCOPE_HEIGHT - SCOPE_RETICLE_SIZE / 2, 0f, 1f))
        if (!center.isFinite || !upper.isFinite || !lower.isFinite ||
            center.w <= .001f || upper.w <= .001f || lower.w <= .001f) return
        val diameter = abs(upper.y / upper.w - lower.y / lower.w)
        val alpha = eased((aim - SCOPE_RETICLE_THRESHOLD) / (SCOPE_OPEN_THRESHOLD - SCOPE_RETICLE_THRESHOLD))
        scopeFrame = ScopeFrame(player, center.x / center.w, center.y / center.w, diameter, alpha)
    }

    @SubscribeEvent
    fun scopeCrosshairLayer(event: RenderGuiLayerEvent.Pre) {
        val mc = Minecraft.getInstance()
        val frame = scopeFrame ?: return
        if (frame.player !== mc.player || !mc.options.cameraType.isFirstPerson ||
            frame.player.mainHandItem.item !is SiloDesignatorItem || frame.alpha <= 0f) return
        val id = event.name
        if (id == VanillaGuiLayers.CROSSHAIR ||
            (id.namespace == "superbwarfare" && (id.path == "cross_hair" || id.path == "crosshair"))) event.isCanceled = true
    }

    @SubscribeEvent
    fun scopeCrosshair(event: RenderGuiEvent.Post) {
        val frame = scopeFrame ?: return
        scopeFrame = null
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui || frame.player !== mc.player || !mc.options.cameraType.isFirstPerson ||
            frame.player.mainHandItem.item !is SiloDesignatorItem || frame.alpha <= 0f) return
        val window = mc.window
        val width = window.width
        val height = window.height
        if (width <= 0 || height <= 0) return
        // Snap in framebuffer pixels so the fine lines sample consistently across GUI scales.
        val diameter = (frame.diameter * height / 2f).roundToInt()
        if (diameter <= 0) return
        val x = ((frame.x + 1f) * width / 2f - diameter / 2f).roundToInt()
        val y = ((1f - frame.y) * height / 2f - diameter / 2f).roundToInt()
        val scaleX = window.guiScaledWidth.toFloat() / width
        val scaleY = window.guiScaledHeight.toFloat() / height
        val gui = event.guiGraphics
        gui.flush()
        gui.pose().pushPose()
        gui.pose().translate(x * scaleX, y * scaleY, 0f)
        gui.pose().scale(scaleX, scaleY, 1f)
        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()
        gui.setColor(131f / 255f, 239f / 255f, 92f / 255f, frame.alpha)
        gui.blit(scopeReticle, 0, 0, diameter, diameter, 0f, 0f, 1, 1, 1, 1)
        gui.setColor(1f, 1f, 1f, 1f)
        RenderSystem.disableBlend()
        gui.pose().popPose()
    }

    private fun updateLaserSounds(minecraft: Minecraft) {
        laserSounds.entries.removeIf { (operator, sound) ->
            val stopped = !projectingLaser(operator)
            if (stopped) sound.stop(minecraft)
            stopped
        }
        for (operator in minecraft.level?.players().orEmpty()) {
            if (projectingLaser(operator)) {
                laserSounds.getOrPut(operator) { DesignatorLaserAudio(operator) }.update(minecraft)
            }
        }
    }

    private fun projectingLaser(player: Player): Boolean {
        val minecraft = Minecraft.getInstance()
        return player.isAlive && !player.isRemoved && player.level() === minecraft.level &&
            (player !== minecraft.player || minecraft.screen == null) &&
            SiloDesignatorItem.missileId(player.mainHandItem) != null
    }

    // The hand pass has its own projection. Carry the world hit as a screen point
    // so it stays under the same pixel while the near end follows the actual model.
    private fun drawHeldLaser(player: Player, view: Matrix4f, pose: PoseStack, buffers: MultiBufferSource) {
        val frame = localLaserFrame?.takeIf { it.player === player } ?: return
        if (!projectingLaser(player)) return
        val nozzle = Matrix4f(view).mul(pose.last().pose()).transformPosition(Vector3f(muzzle))
        val endpoint = Matrix4f(RenderSystem.getProjectionMatrix()).invert()
            .transformProject(Vector3f(frame.screenX, frame.screenY, 0f))
        if (!nozzle.isFinite || !endpoint.isFinite || endpoint.z >= -.001f) return
        val depth = frame.hit.location.distanceTo(player.eyePosition).coerceAtMost(48.0)
            .coerceAtLeast(-nozzle.z.toDouble() + .02)
        val from = Vec3(nozzle.x.toDouble(), nozzle.y.toDouble(), nozzle.z.toDouble())
        val to = Vec3(endpoint.x.toDouble(), endpoint.y.toDouble(), endpoint.z.toDouble()).scale(depth / -endpoint.z)
        pose.pushPose()
        pose.last().pose().set(Matrix4f(view).invert())
        pose.last().normal().set(Matrix3f(view).transpose())
        drawLaserTrace(pose.last(), buffers, from, to, Vec3(0.0, 1.0, 0.0), .22)
        pose.popPose()
    }

    private fun captureLocalLaser(event: RenderLevelStageEvent, minecraft: Minecraft, partial: Float): LocalLaserFrame? {
        val player = minecraft.player ?: return null
        if (!minecraft.options.cameraType.isFirstPerson || !projectingLaser(player)) return null
        val hit = player.pick(SiloMissileEntity.TARGET_RANGE, partial, false)
        val relative = hit.location.subtract(event.camera.position)
        val matrix = WorldHudProjection.matrix(event)
        val clip = matrix.transform(Vector4f(relative.x.toFloat(), relative.y.toFloat(), relative.z.toFloat(), 1f))
        if (!clip.isFinite || clip.w <= .001f) return null
        return LocalLaserFrame(player, hit, clip.x / clip.w, clip.y / clip.w)
    }

    @SubscribeEvent
    fun beam(event: RenderLevelStageEvent) {
        val stage = event.stage
        if (stage != RenderLevelStageEvent.Stage.AFTER_SKY && stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return
        if (ShaderPackCompat.shadowPass()) return
        val minecraft = Minecraft.getInstance()
        val partial = event.partialTick.getGameTimeDeltaPartialTick(false)
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            localLaserFrame = captureLocalLaser(event, minecraft, partial)
            return
        }

        val level = minecraft.level ?: return
        val eye = event.camera.position
        val buffers = minecraft.renderBuffers().bufferSource()
        val pose = event.poseStack.last()
        var drawn = false
        for (missile in missiles) {
            if (missile.guidingTankId == 0 || missile.isRemoved || missile.level() !== level) continue
            val tank = level.getEntity(missile.guidingTankId) as? com.example.sbwhelldiver.entity.BastionEntity ?: continue
            if (!tank.storm || tank.isWreck) continue
            val start = tank.designator(partial).subtract(eye)
            val end = missile.designatorPoint.subtract(eye)
            drawLaserTrace(pose, buffers, start, end, Vec3(0.0, 1.0, 0.0))
            drawn = true
        }
        for (player in level.players()) {
            if (!projectingLaser(player) || player.distanceToSqr(eye) > 128.0 * 128.0) continue
            val local = player === minecraft.player && minecraft.options.cameraType.isFirstPerson
            val frame = if (local) localLaserFrame?.takeIf { it.player === player } else null
            val hit = frame?.hit ?: player.pick(SiloMissileEntity.TARGET_RANGE, partial, false)
            val tracked = if (local) null else missiles.firstOrNull { it.designatorPlayerId == player.id }
            val target = tracked?.designatorPoint ?: hit.location
            val to = target.subtract(eye)
            val forward = player.getViewVector(partial)
            val axis = if (local) to.normalize() else {
                val side = Vec3.directionFromRotation(0f, player.yRot).cross(Vec3(0.0, 1.0, 0.0))
                val vertical = side.cross(forward).normalize()
                val hand = if (player.mainArm == HumanoidArm.RIGHT) 1.0 else -1.0
                val from = player.getEyePosition(partial).subtract(eye)
                    .add(forward.scale(.52)).add(side.scale(hand * .23)).subtract(vertical.scale(.27))
                val travel = to.subtract(from)
                if (travel.dot(forward) <= 0.0) continue
                drawLaserTrace(pose, buffers, from, to, vertical)
                travel.normalize()
            }
            if (hit.type != HitResult.Type.MISS || target != hit.location) {
                val dot = buffers.getBuffer(siloGlow)
                val point = to.subtract(axis.scale(.025))
                val right = Vector3f(1f, 0f, 0f).rotate(event.camera.rotation())
                val up = Vector3f(0f, 1f, 0f).rotate(event.camera.rotation())
                val radius = (.025 + to.length() * .0015).coerceAtMost(.14)
                val horizontal = Vec3(right.x.toDouble(), right.y.toDouble(), right.z.toDouble()).scale(radius)
                val verticalGlow = Vec3(up.x.toDouble(), up.y.toDouble(), up.z.toDouble()).scale(radius)
                warpQuad(dot, pose, point, horizontal, verticalGlow, 0x69ff43, .85f)
            }
            drawn = true
        }
        if (drawn) {
            buffers.endBatch(trace)
            buffers.endBatch(siloGlow)
        }
    }

    private fun drawLaserTrace(pose: PoseStack.Pose, buffers: MultiBufferSource, from: Vec3, to: Vec3, up: Vec3,
                               nearWidthScale: Double = 1.0) {
        val axis = to.subtract(from).normalize()
        val facing = axis.cross(from.add(to)).normalize()
        val width = if (facing.lengthSqr() > .1) facing else axis.cross(up).normalize()
        val vertices = buffers.getBuffer(trace)
        val startWidth = (.005 + from.length() * .00045).coerceAtMost(.023) * nearWidthScale
        val endWidth = (.005 + to.length() * .00045).coerceAtMost(.023)
        // Interpolate to transparent outer edges, leaving a narrow bright core along the center.
        for (sign in listOf(-1.0, 1.0)) {
            val start = from.add(width.scale(startWidth * sign))
            val end = to.add(width.scale(endWidth * sign))
            val outsideStart = from.add(width.scale(startWidth * 6 * sign))
            val outsideEnd = to.add(width.scale(endWidth * 6 * sign))
            warpVertex(vertices, pose, start, .5f, .5f, 0x36ff2c, .48f)
            warpVertex(vertices, pose, outsideStart, .5f, .5f, 0x36ff2c, 0f)
            warpVertex(vertices, pose, outsideEnd, .5f, .5f, 0x36ff2c, 0f)
            warpVertex(vertices, pose, end, .5f, .5f, 0x36ff2c, .48f)
            warpVertex(vertices, pose, from, .5f, .5f, 0xe1ffd0, 1f)
            warpVertex(vertices, pose, start, .5f, .5f, 0x75ff52, .86f)
            warpVertex(vertices, pose, end, .5f, .5f, 0x75ff52, .86f)
            warpVertex(vertices, pose, to, .5f, .5f, 0xe1ffd0, 1f)
        }
    }

    val itemRenderer by lazy {
        val minecraft = Minecraft.getInstance()
        object : BlockEntityWithoutLevelRenderer(minecraft.blockEntityRenderDispatcher, minecraft.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                pose.pushPose()
                pose.translate(.5, .5, .5)
                MachineMesh.draw("silo_designator", "", 0f, pose, buffers, light)
                pose.popPose()
            }
        }
    }
}

// The silo bank uses a random, non-repeating sustain sequence with a 100 ms crossfade.
private class DesignatorLaserAudio(private val operator: Player) {
    private var lastClip = -1
    private var remaining = 0
    private var current: DesignatorLaserSound? = null
    private var outgoing: DesignatorLaserSound? = null

    fun update(minecraft: Minecraft) {
        if (remaining > 0) {
            remaining--
            return
        }

        val previous = current
        if (previous != null) {
            outgoing?.let(minecraft.soundManager::stop)
            previous.fadeOut()
            outgoing = previous
        }

        var index = operator.random.nextInt(if (lastClip < 0) clips.size else clips.size - 1)
        if (lastClip >= 0 && index >= lastClip) index++
        val (media, duration) = clips[index]
        lastClip = index
        remaining = duration - 3
        val sound = DesignatorLaserSound(operator, media, if (previous == null) 6 else 2)
        current = sound
        minecraft.soundManager.play(sound)
    }

    fun stop(minecraft: Minecraft) {
        current?.let(minecraft.soundManager::stop)
        outgoing?.let(minecraft.soundManager::stop)
    }

    companion object {
        private val clips = listOf(
            "163150112" to 35, "439116731" to 30, "468201939" to 29,
            "476285595" to 33, "74238871" to 32, "862556614" to 33
        )
    }
}

private class DesignatorLaserSound(
    private val operator: Player, media: String, private val fadeInTicks: Int
) : AbstractTickableSoundInstance(
    ModSounds.EVENTS.getValue("sfx_solo_silo_guide_$media").get(), SoundSource.PLAYERS, RandomSource.create()
) {
    private var age = 0
    private var fadeOutTicks = -1

    init {
        volume = .02f
        updatePosition()
    }

    fun fadeOut() {
        fadeOutTicks = 2
    }

    override fun tick() {
        age++
        if (fadeOutTicks == 0) {
            stop()
            return
        }
        val gain = if (fadeOutTicks > 0) fadeOutTicks-- / 2f else (age.toFloat() / fadeInTicks).coerceAtMost(1f)
        volume = .50f * gain
        updatePosition()
    }

    private fun updatePosition() {
        x = operator.x
        y = operator.eyeY - .25
        z = operator.z
    }
}

private class MissileFlightSound(private val missile: SiloMissileEntity) : AbstractTickableSoundInstance(
    ModSounds.EVENTS.getValue("sfx_solo_silo_flight").get(), SoundSource.PLAYERS, RandomSource.create()
) {
    init {
        volume = .68f
        x = missile.x
        y = missile.y
        z = missile.z
    }

    override fun tick() {
        if (missile.isRemoved || missile.level() !== Minecraft.getInstance().level) {
            stop()
            return
        }
        x = missile.x
        y = missile.y
        z = missile.z
    }
}

class SiloMissileRenderer(context: EntityRendererProvider.Context) : EntityRenderer<SiloMissileEntity>(context) {
    override fun getTextureLocation(entity: SiloMissileEntity) = BeaconModel.WHITE

    override fun render(entity: SiloMissileEntity, yaw: Float, partial: Float, pose: PoseStack,
                        buffers: MultiBufferSource, light: Int) {
        val direction = entity.renderDirection(partial)
        pose.pushPose()
        pose.mulPose(Quaternionf().rotationTo(0f, 1f, 0f, direction.x.toFloat(), direction.y.toFloat(), direction.z.toFloat()))
        val scale = entity.missileScale
        pose.scale(scale, scale, scale)
        pose.translate(0.0, -SiloMissileEntity.MODEL_ORIGIN_Y, 0.0)
        MachineMesh.draw("solo_silo_missile", "", 0f, pose, buffers, light)
        if (!ShaderPackCompat.shadowPass()) {
            val flicker = sin((entity.tickCount + partial) * 4.1) * .11
            val at = Vec3(0.0, -.36, 0.0)
            val along = Vec3(0.0, .48 + flicker, 0.0)
            val vertices = buffers.getBuffer(siloGlow)
            for (axis in listOf(Vec3(.15, 0.0, 0.0), Vec3(0.0, 0.0, .15))) {
                warpQuad(vertices, pose.last(), at, axis, along, 0xff861f, .87f)
                warpQuad(vertices, pose.last(), at.scale(.7), axis.scale(.55), along.scale(.6), 0xffe6bb, .95f)
            }
        }
        pose.popPose()
        super.render(entity, yaw, partial, pose, buffers, light)
    }
}
