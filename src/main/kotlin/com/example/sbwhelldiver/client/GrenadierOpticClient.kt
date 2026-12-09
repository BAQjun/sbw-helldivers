package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.GrenadierBattlementEntity
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.neoforged.api.distmarker.Dist
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.common.Mod

/** World-space reticle fixed to the grenadier's optical axis. */
@EventBusSubscriber(modid=MOD_ID,value=[Dist.CLIENT])
object GrenadierOpticClient {
    // Forge resolves this SRG name in both production and the development runtime.
    private val setCameraPosition by lazy {
        net.neoforged.fml.util.ObfuscationReflectionHelper.findMethod(net.minecraft.client.Camera::class.java,"setPosition",net.minecraft.world.phys.Vec3::class.java)
    }
    private val legacyDot = ResourceLocation.fromNamespaceAndPath("superbwarfare", "textures/crosshair/dot.png")
    private val snapshotDot = ResourceLocation.fromNamespaceAndPath("superbwarfare", "textures/overlay/crosshair/point.png")
    private val reticleType by lazy {
        val texture = if (Minecraft.getInstance().resourceManager.getResource(legacyDot).isPresent) legacyDot else snapshotDot
        RenderType.entityTranslucentEmissive(texture)
    }
    internal var nativeSightFrames=0;private set
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    fun camera(e:net.neoforged.neoforge.client.event.ViewportEvent.ComputeCameraAngles) {
        val mc=Minecraft.getInstance();val p=mc.player ?: return
        val d=HmgClient.mounted() as? GrenadierBattlementEntity ?: return
        if(d.throughSight()) {
            val yaw=d.yRot+net.minecraft.util.Mth.wrapDegrees(p.yRot-d.yRot).coerceIn(-60f,60f)
            val pitch=p.xRot.coerceIn(-45f,35f)
            if(yaw!=p.yRot){p.yRot=yaw;p.yRotO=yaw}
            if(pitch!=p.xRot){p.xRot=pitch;p.xRotO=pitch}
        }
        // Resolve the final camera pose after the native seat/free-look camera layers.
        setCameraPosition.invoke(e.camera,d.getCameraPosition(e.partialTick.toFloat(),p,HmgClient.aiming(),mc.options.cameraType.isFirstPerson))
        val rotation=d.getCameraRotation(e.partialTick.toFloat(),p,HmgClient.aiming(),mc.options.cameraType.isFirstPerson)
        e.yaw=rotation.x;e.pitch=rotation.y;e.roll=0f
    }
    @SubscribeEvent fun render(e:RenderLevelStageEvent) {
        if(e.stage!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return
        val d=HmgClient.mounted() as? GrenadierBattlementEntity ?: return
        if(!d.throughSight())return
        val mc=Minecraft.getInstance()
        if (mc.player == null) return
        val eye=d.opticalCameraPosition(e.partialTick.getGameTimeDeltaPartialTick(false))
        val delta=eye.subtract(e.camera.position);val pose=e.poseStack
        val buffers=mc.renderBuffers().bufferSource()
        pose.pushPose()
        try {
            pose.translate(delta.x,delta.y,delta.z)
            pose.mulPose(Axis.YP.rotationDegrees(180f-d.interpolatedYaw(e.partialTick.getGameTimeDeltaPartialTick(false))))
            pose.mulPose(Axis.XP.rotationDegrees(-d.interpolatedPitch(e.partialTick.getGameTimeDeltaPartialTick(false))))
            pose.translate(0.0, 0.0, -.12)
            val frame = pose.last()
            val buffer = buffers.getBuffer(reticleType)
            val half = .0036f
            fun vertex(x: Float, y: Float, u: Float, v: Float) {
                buffer.addVertex(frame, x, y, 0f)
                    .setColor(255, 24, 12, 255).setUv(u, v)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(frame, 0f, 0f, 1f)
            }
            vertex(-half, -half, 0f, 1f)
            vertex(half, -half, 1f, 1f)
            vertex(half, half, 1f, 0f)
            vertex(-half, half, 0f, 0f)
            nativeSightFrames++
        } finally {
            pose.popPose()
        }
    }
}
