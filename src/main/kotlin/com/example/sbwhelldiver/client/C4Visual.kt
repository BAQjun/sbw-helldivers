package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.init.ModKeyMappings
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.C4ChargeEntity
import com.example.sbwhelldiver.item.C4Backpack
import com.example.sbwhelldiver.item.C4Loadout
import com.example.sbwhelldiver.network.BeaconNetwork
import com.example.sbwhelldiver.network.C4ActionPacket
import com.example.sbwhelldiver.network.C4RackStatePacket
import com.example.sbwhelldiver.network.C4StatePacket
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.player.PlayerModelPart
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.InputEvent
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import org.joml.Quaternionf
import org.joml.Vector3f

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object C4Visual {
    private val hiddenByCount = (0..C4Backpack.CAPACITY).map { count ->
        ((count + 1)..C4Backpack.CAPACITY).map { "ammo_box_0$it" }.toSet()
    }
    private var animatedPlayer: LocalPlayer? = null
    private var animation: C4Loadout.Action? = null
    private var animationStart = 0
    private var animationTicks = 1

    internal fun receive(state: C4StatePacket) {
        val player = Minecraft.getInstance().player ?: return
        C4Loadout.updateClient(player, state)
        if (state.animation == C4StatePacket.AMMO_ONLY) return
        animatedPlayer = player
        animation = C4Loadout.Action.entries.getOrNull(state.animation).takeIf { state.slot >= 0 }
        animation?.let {
            animationStart = player.tickCount
            animationTicks = state.duration.coerceIn(1, it.ticks)
        }
    }

    internal fun receiveRackState(state: C4RackStatePacket) {
        val player = Minecraft.getInstance().level?.getEntity(state.playerId) as? Player ?: return
        C4Loadout.updateRackCount(player, state.count)
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun interceptMouse(event: InputEvent.MouseButton.Pre) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        if (minecraft.screen != null || C4Loadout.selected(player) == null) return
        val use = minecraft.options.keyUse.matchesMouse(event.button)
        val attack = minecraft.options.keyAttack.matchesMouse(event.button)
        if (!use && !attack) return
        // SBW consumes a GunItem's fire/zoom buttons before vanilla interaction events.
        event.isCanceled = true
        if (event.action == InputConstants.PRESS && !ModKeyMappings.INTERACT.matchesMouse(event.button)) {
            sendAction(use)
        }
    }

    @SubscribeEvent
    fun onKeyPressed(event: InputEvent.Key) {
        if (event.action != InputConstants.PRESS) return
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        if (minecraft.screen != null || C4Loadout.selected(player) == null) return
        if (ModKeyMappings.INTERACT.matches(event.key, event.scanCode)) return
        val use = minecraft.options.keyUse.matches(event.key, event.scanCode)
        if (use || minecraft.options.keyAttack.matches(event.key, event.scanCode)) sendAction(use)
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun preventRegularInteraction(event: InputEvent.InteractionKeyMappingTriggered) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        if (C4Loadout.selected(player) == null || (!event.isAttack && !event.isUseItem)) return
        event.isCanceled = true
        event.setSwingHand(false)
    }

    private fun sendAction(detonate: Boolean) {
        val packet = if (detonate) C4ActionPacket(true) else {
            val settings = ShieldPoseSettings.get().c4
            C4ActionPacket(false, settings.clip(C4Loadout.Action.THROW).ticks,
                settings.clip(C4Loadout.Action.RECOVER).ticks, settings.clip(C4Loadout.Action.RELOAD).ticks)
        }
        BeaconNetwork.CHANNEL.sendToServer(packet)
    }

    @SubscribeEvent
    fun clearPlayerAnimation(event: net.minecraftforge.event.TickEvent.ClientTickEvent) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return
        val minecraft = Minecraft.getInstance()
        if (minecraft.player !== animatedPlayer) {
            animatedPlayer = null
            animation = null
        }
    }

    @JvmStatic
    fun drawHands(player: LocalPlayer, partial: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int): Boolean {
        val chamber = C4Loadout.clientChamber(player) ?: return false
        val renderer = Minecraft.getInstance().entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return false
        val action = animation.takeIf { animatedPlayer === player }
        val elapsed = player.tickCount - animationStart + partial
        val settings = ShieldPoseSettings.get().c4
        val frame = when (action) {
            C4Loadout.Action.THROW, C4Loadout.Action.RECOVER, C4Loadout.Action.RELOAD ->
                settings.clip(action).at(elapsed, animationTicks.toFloat())
            C4Loadout.Action.THROW_HOLD -> settings.clip(action).endFrame
            C4Loadout.Action.STOW -> settings.clip(action).at(elapsed)
            else -> if (action != null && elapsed < animationTicks) settings.clip(action).at(elapsed)
                else settings.idle.startFrame
        }
        val showCharge = chamber > 0 || action == C4Loadout.Action.RELOAD && elapsed >= animationTicks * .6f
        drawHand(player, renderer, frame.left, settings.leftMount, true, showCharge, pose, buffers, light)
        drawHand(player, renderer, frame.right, settings.rightMount, false, true, pose, buffers, light)
        return true
    }

    internal fun drawHand(player: LocalPlayer, renderer: PlayerRenderer, grip: C4PoseSettings.Grip,
                         mount: C4PoseSettings.Mount, left: Boolean, showItem: Boolean, pose: PoseStack, buffers: MultiBufferSource, light: Int, mesh: String = if (left) "c4_charge" else "c4_remote") {
        val arm = if (left) renderer.model.leftArm else renderer.model.rightArm
        val sleeve = if (left) renderer.model.leftSleeve else renderer.model.rightSleeve
        val sleevePart = if (left) PlayerModelPart.LEFT_SLEEVE else PlayerModelPart.RIGHT_SLEEVE
        val texture = renderer.getTextureLocation(player)
        val centerX = if (left) 1f / 16 else -1f / 16

        pose.pushPose()
        pose.translate(grip.position.x, grip.position.y, grip.position.z)
        pose.mulPose(ShieldPoseSettings.rotation(grip.rotation))
        pose.pushPose()
        pose.mulPose(Axis.XP.rotationDegrees(-73f))
        pose.translate(-centerX, -.5625f, 0f)
        drawArmPart(arm, pose, buffers, RenderType.entitySolid(texture), light)
        if (player.isModelPartShown(sleevePart)) drawArmPart(sleeve, pose, buffers, RenderType.entityTranslucent(texture), light)
        pose.popPose()

        if (showItem) {
            pose.translate(mount.position.x, mount.position.y, mount.position.z)
            pose.mulPose(ShieldPoseSettings.rotation(mount.rotation))
            pose.scale(mount.scale, mount.scale, mount.scale)
            MachineMesh.draw(mesh, "", 0f, pose, buffers, light)
        }
        pose.popPose()
    }

    internal fun drawArmPart(part: ModelPart, pose: PoseStack, buffers: MultiBufferSource, type: RenderType, light: Int) {
        val original = part.storePose()
        val visible = part.visible
        val skip = part.skipDraw
        try {
            part.setPos(0f, 0f, 0f)
            part.setRotation(0f, 0f, 0f)
            part.visible = true
            part.skipDraw = false
            part.render(pose, buffers.getBuffer(type), light, OverlayTexture.NO_OVERLAY)
        } finally {
            part.loadPose(original)
            part.visible = visible
            part.skipDraw = skip
        }
    }

    internal fun drawPack(stack: ItemStack, pose: PoseStack, buffers: MultiBufferSource, light: Int,
                          wearer: Player? = null) {
        val visible = if (wearer == null) C4Backpack.charges(stack) else C4Loadout.rackCount(wearer, stack)
        MachineMesh.draw("c4_backpack", "", 0f, pose, buffers, light,
            hiddenNodeNames = hiddenByCount[visible.coerceIn(0, C4Backpack.CAPACITY)])
    }

    val packItemRenderer by lazy { renderer(true) }
    val remoteItemRenderer by lazy { renderer(false) }

    private fun renderer(pack: Boolean): BlockEntityWithoutLevelRenderer {
        val minecraft = Minecraft.getInstance()
        return object : BlockEntityWithoutLevelRenderer(minecraft.blockEntityRenderDispatcher, minecraft.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                pose.pushPose()
                pose.translate(.5, .5, .5)
                if (pack) {
                    pose.scale(1.55f, 1.55f, 1.55f)
                    pose.translate(0.0, -.105, -.10)
                    drawPack(stack, pose, buffers, light)
                } else {
                    MachineMesh.draw("c4_remote", "", 0f, pose, buffers, light)
                }
                pose.popPose()
            }
        }
    }
}

class C4ChargeRenderer(context: EntityRendererProvider.Context) : EntityRenderer<C4ChargeEntity>(context) {
    private val signal = RenderType.entityTranslucentEmissive(
        ResourceLocation(MOD_ID, "textures/particle/blast_glow.png")
    )

    override fun getTextureLocation(entity: C4ChargeEntity): ResourceLocation = BeaconModel.WHITE

    override fun getRenderOffset(entity: C4ChargeEntity, partial: Float): Vec3 = entity.renderOffset(partial)

    override fun render(entity: C4ChargeEntity, yaw: Float, partial: Float, pose: PoseStack,
                        buffers: MultiBufferSource, light: Int) {
        val age = entity.tickCount + partial
        val normal = entity.renderNormal(partial)
        val rotation = if (normal == null) {
            Axis.XP.rotationDegrees(age * 24f)
        } else {
            // The lamp is on the mesh's negative-Z face. Leave the attachment side against the block.
            Quaternionf().rotationTo(0f, 0f, 1f, normal.x.toFloat(), normal.y.toFloat(), normal.z.toFloat())
                .rotateY(Math.PI.toFloat())
        }
        val scale = C4ChargeEntity.WORLD_SCALE
        val offset = normal?.scale(.025 * scale) ?: Vec3.ZERO
        val flash = (1f - (age % 16f) / 6f).coerceIn(0f, 1f)
        pose.pushPose()
        pose.translate(offset.x, offset.y, offset.z)
        pose.mulPose(rotation)
        pose.scale(scale, scale, scale)
        MachineMesh.draw("c4_charge", "", 0f, pose, buffers, light, armedGlow = flash > .08f)
        pose.popPose()

        if (flash > 0f && !ShaderPackCompat.shadowPass()) {
            val lamp = Vector3f(.01675f, .0371f, -.050f).mul(scale).rotate(rotation)
            val center = offset.add(lamp.x.toDouble(), lamp.y.toDouble(), lamp.z.toDouble())
            val minecraft = Minecraft.getInstance()
            val distance = entity.distanceTo(minecraft.cameraEntity ?: entity)
            val size = (.24 + distance * .004).coerceAtMost(.70)
            val right = Vec3(size, 0.0, 0.0)
            val up = Vec3(0.0, size, 0.0)
            pose.pushPose()
            pose.translate(center.x, center.y, center.z)
            pose.mulPose(minecraft.entityRenderDispatcher.cameraOrientation())
            val vertices = buffers.getBuffer(signal)
            warpQuad(vertices, pose.last(), Vec3.ZERO, right, up, 0xFF2319, flash * .90f)
            warpQuad(vertices, pose.last(), Vec3.ZERO, right.scale(.25), up.scale(.25), 0xFF6D43, flash)
            pose.popPose()
        }
        super.render(entity, yaw, partial, pose, buffers, light)
    }
}
