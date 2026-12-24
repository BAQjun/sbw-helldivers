package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.network.BeaconNetwork
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.InputEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.client.settings.KeyConflictContext
import com.example.sbwhelldiver.item.StimContainer
import com.example.sbwhelldiver.network.StimRequest
import net.minecraft.client.KeyMapping
import org.lwjgl.glfw.GLFW
import kotlin.math.roundToInt

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object StimVisual {
    val key = KeyMapping("key.sbw_helldiver.stim", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_V, "key.categories.sbw_helldiver")
    private val icon = ResourceLocation(MOD_ID, "textures/gui/stim.png")
    private var owner: LocalPlayer? = null
    private var start = 0
    private var duration = 0

    fun play(ticks: Int) {
        val player = Minecraft.getInstance().player ?: return
        owner = player
        start = player.tickCount
        duration = ticks
    }

    @SubscribeEvent
    fun tick(event: net.minecraftforge.event.TickEvent.ClientTickEvent) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return
        val mc = Minecraft.getInstance()
        val player = mc.player
        if (player !== owner || player == null || !player.isAlive || player.tickCount - start >= duration) owner = null
        if (!key.consumeClick()) return
        while (key.consumeClick()) { /* coalesce repeats */ }
        if (mc.screen != null || player == null || player.isSpectator || owner != null ||
            (StimContainer.available(player) ?: 0) == 0) return
        val clip = ShieldPoseSettings.get().stimInject
        val ticks = clip.ticks.coerceIn(10, 30)
        BeaconNetwork.CHANNEL.sendToServer(StimRequest(ticks, (clip.midpoint * ticks).roundToInt()))
    }

    @SubscribeEvent
    fun blockInteraction(event: InputEvent.InteractionKeyMappingTriggered) {
        if (owner != null) {
            event.isCanceled = true
            event.setSwingHand(false)
        }
    }

    // Render a temporary hand without swapping inventory stacks or overwriting the selected slot.
    @JvmStatic
    fun drawHands(player: LocalPlayer, partial: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int): Boolean {
        val injecting = owner === player
        if (!injecting && player.mainHandItem.item !is StimContainer) return false
        val renderer = Minecraft.getInstance().entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return false
        val settings = ShieldPoseSettings.get()
        val frame = if (injecting) settings.stimInject.at(player.tickCount - start + partial, duration.toFloat())
            else settings.stimIdle
        if (injecting) C4Visual.drawHand(player, renderer, frame.left, settings.stimMount, true, false, pose, buffers, light)
        C4Visual.drawHand(player, renderer, frame.right, settings.stimMount, false, true, pose, buffers, light, "stim")
        return true
    }

    @SubscribeEvent
    fun hud(event: net.minecraftforge.client.event.RenderGuiEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (mc.options.hideGui || mc.screen != null || !player.isAlive || player.isSpectator) return
        val count = StimContainer.available(player) ?: return
        val gui = event.guiGraphics
        val occupied = (mc.gui as net.minecraftforge.client.gui.overlay.ForgeGui).let { maxOf(24, it.leftHeight, it.rightHeight) }
        val x = gui.guiWidth() / 2 - 89
        val y = gui.guiHeight() - occupied - 20
        gui.blit(icon, x, y, 16, 16, 0f, 0f, 64, 64, 64, 64)
        gui.drawString(mc.font, "×$count", x + 13, y + 4, 0xFFFFFF, true)
    }
}
