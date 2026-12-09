package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.entity.ArmedHellbombBackpackEntity
import com.example.sbwhelldiver.entity.HellbombEntity
import com.example.sbwhelldiver.entity.HellbombAudio
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack

class HellbombRenderer(context: EntityRendererProvider.Context) : EntityRenderer<HellbombEntity>(context) {
    override fun getTextureLocation(entity: HellbombEntity): ResourceLocation = BeaconModel.WHITE

    override fun getRenderOffset(entity: HellbombEntity, partial: Float): net.minecraft.world.phys.Vec3 {
        if (entity.landed || entity.flightArrival < 0L) return net.minecraft.world.phys.Vec3.ZERO
        val trackedY = net.minecraft.util.Mth.lerp(partial.toDouble(), entity.yo, entity.y)
        val sampledY = entity.flightHeight(entity.level().gameTime + partial.toDouble())
        return net.minecraft.world.phys.Vec3(0.0, sampledY - trackedY, 0.0)
    }

    override fun render(entity: HellbombEntity, yaw: Float, partial: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        pose.pushPose()
        pose.mulPose(Axis.YP.rotationDegrees(-yaw))
        scaleModel(pose)
        val armed = entity.fuseEnd > 0
        val now = entity.level().gameTime
        val animation = if (armed) "activate" else ""
        val time = if (armed) ((now - entity.fuseStart + partial) / 20f).coerceIn(0f, HellbombEntity.ARMING_TICKS / 20f) else 0f
        drawModel(animation, time, pose, buffers, light)
        if (entity.terminalReady) {
            pose.pushPose()
            if (armed) MachineMesh.applyNodePose("hellbomb", "console", animation, time, pose)
            screen(entity, pose, buffers)
            pose.popPose()
        }
        pose.popPose()
        super.render(entity, yaw, partial, pose, buffers, light)
    }

    private fun screen(entity: HellbombEntity, pose: PoseStack, buffers: MultiBufferSource) {
        val center = HellbombEntity.SCREEN_CENTER
        pose.pushPose()
        pose.translate(center.x, center.y, center.z - .003)
        pose.mulPose(Axis.YP.rotationDegrees(180f))
        pose.scale(.00325f, -.00325f, .00325f)
        panel(pose, buffers, -72f, -40f, 144f, 80f, 0xff081416.toInt())
        val armed = entity.fuseEnd > 0
        val now = entity.level().gameTime
        if (armed) {
            drawArmedScreen(entity, now, pose, buffers)
        } else {
            for (i in 0 until HellbombEntity.CODE_LENGTH) {
                val color = when {
                    entity.errorUntil > entity.level().gameTime -> 0xffff554d.toInt()
                    i < entity.progress -> 0xffffe370.toInt()
                    else -> 0xffefeccd.toInt()
                }
                ArrowGlyph.forEachPixel(entity.direction(i)) { x, y ->
                    panel(pose, buffers, -56f + i * 20f + 2f * x, -6f + 2f * y, 2f, 2f, color)
                }
            }
        }
        pose.popPose()
    }

    companion object {
        private val oldLiftGeometry = setOf("lift_sleeve")
        private const val COUNTDOWN_DISPLAY_DELAY = 24
        private val bootLog = listOf(
            "SE OS / POST",
            "RAM ............. OK",
            "CPU ............. OK",
            "NET ........... LINK",
            "I/O .......... READY",
            "UPLINK ...... ONLINE",
            "",
            "OS LOAD",
            "SE_OS.sys",
            "desktop.sys",
            "liberty_engine.sys",
            "IO.sys",
            "network.sys",
            "",
            "SYSTEM READY"
        )

        internal fun scaleModel(pose: PoseStack) {
            val scale = HellbombEntity.MODEL_SCALE
            val footY = HellbombEntity.MODEL_FOOT_Y
            pose.translate(0.0, footY, 0.0)
            pose.scale(scale, scale, scale)
            pose.translate(0.0, -footY, 0.0)
        }

        internal fun drawModel(animation: String, time: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
            MachineMesh.draw("hellbomb", animation, time, pose, buffers, light, hiddenNodeNames = oldLiftGeometry)
        }
    }

    private fun drawArmedScreen(entity: HellbombEntity, now: Long, pose: PoseStack, buffers: MultiBufferSource) {
        val elapsed = (now - entity.fuseStart).coerceAtLeast(0)
        val visible = (1 + elapsed).coerceAtMost(bootLog.size.toLong()).toInt()
        for (i in 0 until visible) {
            val line = bootLog[i]
            if (line.isNotEmpty()) {
                displayText(line, -62f, -34f + i * 4.65f, .48f, 0xffd4d8df.toInt(), pose, buffers, centered = false)
            }
        }

        drawHellbombWarnings(24f, 1f, pose, buffers)
        if (elapsed >= COUNTDOWN_DISPLAY_DELAY) {
            val seconds = ((entity.fuseEnd - now).coerceAtLeast(0) + 19) / 20
            val scale = 1.7f
            val top = -Minecraft.getInstance().font.lineHeight * scale / 2
            displayText(seconds.toString(), 0f, top, scale, 0xfff8f8f4.toInt(), pose, buffers)
        }
    }

    private fun panel(pose: PoseStack, buffers: MultiBufferSource, x: Float, y: Float, w: Float, h: Float, color: Int) {
        val vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(BeaconModel.WHITE))
        val transform = pose.last()
        val depth = if (color == 0xff081416.toInt()) 0f else .25f
        fun vertex(px: Float, py: Float, u: Float, v: Float) {
            vertices.vertex(transform.pose(), px, py, depth)
                .color(color ushr 16 and 255, color ushr 8 and 255, color and 255, 255)
                .uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(transform.normal(), 0f, 0f, 1f).endVertex()
        }
        vertex(x, y, 0f, 0f)
        vertex(x, y + h, 0f, 1f)
        vertex(x + w, y + h, 1f, 1f)
        vertex(x + w, y, 1f, 0f)
    }
}

private const val HELLBOMB_WARNING = "\u26a0"

private fun drawHellbombWarnings(offset: Float, scale: Float, pose: PoseStack, buffers: MultiBufferSource) {
    val color = 0xffe8cd58.toInt()
    val top = -5f * scale
    displayText(HELLBOMB_WARNING, -offset, top, scale, color, pose, buffers)
    displayText(HELLBOMB_WARNING, offset, top, scale, color, pose, buffers)
}

private fun displayText(text: String, x: Float, y: Float, scale: Float, color: Int,
                        pose: PoseStack, buffers: MultiBufferSource, centered: Boolean = true) {
    val font = Minecraft.getInstance().font
    pose.pushPose()
    val left = if (centered) x - font.width(text) * scale / 2 else x
    pose.translate(left.toDouble(), y.toDouble(), .5)
    pose.scale(scale, scale, 1f)
    font.drawInBatch(text, 0f, 0f, color, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL,
        0, LightTexture.FULL_BRIGHT)
    pose.popPose()
}

class ArmedHellbombBackpackRenderer(context: EntityRendererProvider.Context) : EntityRenderer<ArmedHellbombBackpackEntity>(context) {
    override fun getTextureLocation(entity: ArmedHellbombBackpackEntity): ResourceLocation = BeaconModel.WHITE

    override fun render(entity: ArmedHellbombBackpackEntity, yaw: Float, partial: Float, pose: PoseStack,
                        buffers: MultiBufferSource, light: Int) {
        pose.pushPose()
        pose.mulPose(Axis.YP.rotationDegrees(-yaw))
        pose.translate(0.0, .10, 0.0)
        HellbombBackpackVisual.draw(pose, buffers, light, entity.fuseEnd, entity.level().gameTime, partial)
        pose.popPose()
        super.render(entity, yaw, partial, pose, buffers, light)
    }
}

internal object HellbombBackpackVisual {
    // Centers of the three display panes on the reduced mesh, facing outward.
    private class Screen(val x: Double, val y: Double, val z: Double, val yaw: Float)
    private val screens = listOf(
        Screen(0.0, 2.651 / 16, -6.069 / 16 - .001, 180f),
        Screen(2.398 / 16 + .001, 1.358 / 16, -3.5775 / 16, 90f),
        Screen(-2.398 / 16 - .001, 1.358 / 16, -3.5775 / 16, -90f)
    )

    fun draw(pose: PoseStack, buffers: MultiBufferSource, light: Int, fuseEnd: Long = 0,
             gameTime: Long = 0, partial: Float = 0f) {
        val armed = fuseEnd > 0
        val elapsed = HellbombAudio.elapsedSeconds(fuseEnd, gameTime, partial)
        MachineMesh.draw("hellbomb_backpack", if (armed) "activate" else "", elapsed, pose, buffers, light,
            armedGlow = armed && elapsed >= 1.8f)
        if (!armed || elapsed < 10f / 3f) return

        val font = Minecraft.getInstance().font
        val seconds = ((fuseEnd - gameTime).coerceAtLeast(0L) + 19) / 20
        val text = seconds.toString()
        val width = font.width(text)
        val warningScale = .8f
        val warningOffset = (width + font.width(HELLBOMB_WARNING) * warningScale) / 2 + 2f
        for (screen in screens) {
            pose.pushPose()
            pose.translate(screen.x, screen.y, screen.z)
            pose.mulPose(Axis.YP.rotationDegrees(screen.yaw))
            pose.scale(.0048f, -.0048f, .0048f)
            displayText(text, 0f, -font.lineHeight / 2f, 1f, 0xfff9f5e9.toInt(), pose, buffers)
            drawHellbombWarnings(warningOffset, warningScale, pose, buffers)
            pose.popPose()
        }
    }

    val itemRenderer by lazy {
        val mc = Minecraft.getInstance()
        object : BlockEntityWithoutLevelRenderer(mc.blockEntityRenderDispatcher, mc.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                MachineMesh.drawModelItem("hellbomb_backpack", pose, buffers, light)
            }
        }
    }
}

