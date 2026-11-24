package com.example.sbwhelldiver.client

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack

internal object ShieldPackVisual {
    fun draw(pose: PoseStack, buffers: MultiBufferSource, light: Int) =
        MachineMesh.draw("shield_pack", "", 0f, pose, buffers, light)

    val itemRenderer by lazy {
        val minecraft = Minecraft.getInstance()
        object : BlockEntityWithoutLevelRenderer(minecraft.blockEntityRenderDispatcher, minecraft.entityModels) {
            override fun renderByItem(stack: ItemStack, context: ItemDisplayContext, pose: PoseStack,
                                      buffers: MultiBufferSource, light: Int, overlay: Int) {
                pose.pushPose()
                pose.translate(.5, .5, .5)
                pose.scale(1.65f, 1.65f, 1.65f)
                pose.translate(0.0, -.065, -.028)
                draw(pose, buffers, light)
                pose.popPose()
            }
        }
    }
}
