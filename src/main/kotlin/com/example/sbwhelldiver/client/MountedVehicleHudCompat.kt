package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.example.sbwhelldiver.MOD_ID
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object MountedVehicleHudCompat {
    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun restoreItemDepth(event: RenderGuiLayerEvent.Post) {
        if (event.name.namespace != "superbwarfare" || Minecraft.getInstance().player?.vehicle !is VehicleEntity) return

        // SBW's vehicle HUD disables depth writes. The following hotbar and inventory item models need them.
        RenderSystem.depthMask(true)
        RenderSystem.enableDepthTest()
    }
}
