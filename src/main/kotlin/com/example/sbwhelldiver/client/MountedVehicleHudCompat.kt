package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.example.sbwhelldiver.MOD_ID
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.RenderGuiOverlayEvent
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object MountedVehicleHudCompat {
    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun restoreItemDepth(event: RenderGuiOverlayEvent.Post) {
        if (event.overlay.id.namespace != "superbwarfare" || Minecraft.getInstance().player?.vehicle !is VehicleEntity) return

        // SBW's vehicle HUD disables depth writes. The following hotbar and inventory item models need them.
        RenderSystem.depthMask(true)
        RenderSystem.enableDepthTest()
    }
}
