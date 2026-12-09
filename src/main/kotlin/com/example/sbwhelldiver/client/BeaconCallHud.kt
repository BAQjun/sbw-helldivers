package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.AbstractHellpodEntity
import com.example.sbwhelldiver.entity.StratagemMarker
import com.example.sbwhelldiver.stratagem.Stratagems
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.RenderLevelStageEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import org.joml.Quaternionf
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Screen-space label at the beam's intersection with the crosshair's horizontal row. */
@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object BeaconCallHud : ResourceManagerReloadListener {
    const val ICON_SIZE = 12
    const val AIM_MARGIN = 32
    const val TITLE_COLOR = 0xFFDB4A
    data class Label(val entity: Entity, val iconKey: String, val translation: String, val ticks: Long, val arrived: Boolean, val ongoing: Boolean,
                     val x: Int, val y: Int, val iconSize: Int, val distance: Double)
    var label: Label? = null
        private set
    private var projectionDiagnostics = 0
    private val whiteIcons = mutableMapOf<String, ResourceLocation>()
    fun hasWhiteIcon(key: String): Boolean = key in whiteIcons

    override fun onResourceManagerReload(manager: ResourceManager) {
        val mc = Minecraft.getInstance()
        whiteIcons.values.forEach { mc.textureManager.release(it) }
        whiteIcons.clear()
        // Derive the shared HUD silhouette while preserving coloured inventory and loadout cards.
        val sources=(Stratagems.definitions+Stratagems.equipmentDeployment+Stratagems.resupply+Stratagems.hellbomb).map{it.id to it.icon}
        sources.distinctBy{it.first}.forEach { (id,texture) ->
            val hudTexture = ResourceLocation(MOD_ID, "textures/gui/stratagem/$id.png")
            val resource = manager.getResource(hudTexture).or { manager.getResource(texture) }.orElse(null)
                ?: return@forEach
            resource.open().use { stream ->
                NativeImage.read(stream).use { source ->
                    val mask = NativeImage(source.width, source.height, false)
                    for (y in 0 until source.height) for (x in 0 until source.width) {
                        val pixel = source.getPixelRGBA(x, y)
                        val lit = max(max(pixel and 255, (pixel ushr 8) and 255), (pixel ushr 16) and 255) >= 80
                        mask.setPixelRGBA(x, y, if (lit) (pixel and 0xFF000000.toInt()) or 0xFFFFFF else 0)
                    }
                    val location = ResourceLocation(MOD_ID, "dynamic/call_icon/$id")
                    mc.textureManager.register(location, DynamicTexture(mask))
                    whiteIcons[id] = location
                }
            }
        }
    }

    @SubscribeEvent fun project(event: RenderLevelStageEvent) {
        if (event.stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return
        val mc = Minecraft.getInstance()
        label = null
        val level = mc.level ?: return
        if (mc.options.hideGui || mc.screen != null) return
        val camera = event.camera.position
        // Camera rotation is independent of the temporary world-render pose stack.
        val view = Matrix4f().rotationY(Math.PI.toFloat()).rotate(Quaternionf(event.camera.rotation()).conjugate())
        val matrix = Matrix4f(event.projectionMatrix).mul(view)
        val width = mc.window.guiScaledWidth
        val height = mc.window.guiScaledHeight
        val beamHeight = AbstractHellpodEntity.descentSpawnHeight().toFloat()
        var closest = Double.POSITIVE_INFINITY
        fun projectCandidate(entity:Entity,anchor:Vec3,key:String,translation:String,ticks:Long,arrived:Boolean=false,ongoing:Boolean=false) {
            if(entity.isRemoved)return
            val x = (anchor.x - camera.x).toFloat()
            val z = (anchor.z - camera.z).toFloat()
            val bottom = matrix.transform(Vector4f(x, (anchor.y + .2 - camera.y).toFloat(), z, 1f))
            val top = matrix.transform(Vector4f(x, (anchor.y + beamHeight - camera.y).toFloat(), z, 1f))
            // At screen-centre Y, clip-space Y is zero. Intersect the entire visible beam, not its base.
            if (java.lang.Boolean.getBoolean("sbw_helldiver.beaconSmokeTest") && entity.x > 590 && projectionDiagnostics++ < 3) {
                com.example.sbwhelldiver.LOGGER.info("CALL_HUD_PROJECTION: camera={} marker={} rotation={} bottom={} top={}", camera, anchor, event.camera.rotation(), bottom, top)
            }
            val dy = top.y - bottom.y
            if (abs(dy) < 1e-6) return
            val fraction = -bottom.y / dy
            if (fraction !in 0f..1f) return
            val point = bottom.lerp(top, fraction)
            if (point.w <= 1e-5f || point.z < -point.w || point.z > point.w) return
            val screenX = (point.x / point.w * .5f + .5f) * width
            val miss = abs(screenX - width / 2.0)
            if (miss > AIM_MARGIN || miss >= closest) return
            closest = miss
            label = Label(entity,key,translation,ticks,arrived,ongoing,screenX.roundToInt(),height/2,ICON_SIZE,anchor.distanceTo(mc.player?.position()?:camera))
        }
        for(entity in level.entitiesForRendering())when(entity) {
            is StratagemMarker->if(entity.hasBeaconBeam && entity.elapsedTicks>0)entity.stratagem?.let{def->
                val ongoing=entity.isSustainedOrbital&&entity.orbitalFiredAt>=0
                projectCandidate(entity,entity.position(),def.id,def.translation,(if(ongoing)entity.orbitalActivityLeft else entity.ticksLeft).toLong(),entity.hasArrived,ongoing)
            }
        }
    }

    internal fun drawWhiteIcon(gui: GuiGraphics, key: String, x: Int, y: Int, size: Int, tint: Int): Boolean {
        val icon = whiteIcons[key] ?: return false
        blitWhiteIcon(gui, icon, x, y, size, tint, 1f)
        return true
    }

    private fun blitWhiteIcon(gui: GuiGraphics, icon: ResourceLocation, x: Int, y: Int, size: Int, tint: Int, opacity: Float) {
        gui.flush()
        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()
        gui.setColor(((tint ushr 16) and 255) / 255f, ((tint ushr 8) and 255) / 255f, (tint and 255) / 255f, opacity)
        gui.blit(icon, x, y, size, size, 0f, 0f, 1, 1, 1, 1)
        gui.setColor(1f, 1f, 1f, 1f)
        RenderSystem.disableBlend()
    }

    fun draw(gui: GuiGraphics, partial: Float) {
        val mc = Minecraft.getInstance()
        val current = label ?: return
        if (mc.options.hideGui || mc.screen != null || current.entity.isRemoved || current.entity.level() !== mc.level) return
        if ((current.entity as? StratagemMarker)?.hasBeaconBeam == false) return
        val icon = whiteIcons[current.iconKey]
        val x = current.x + 10
        val y = current.y - ICON_SIZE / 2
        if (icon != null) {
            gui.fill(x - 1, y - 1, x + ICON_SIZE + 1, y + ICON_SIZE + 1, 0x50000000)
            blitWhiteIcon(gui, icon, x, y, ICON_SIZE, 0xDADADA, .65f)
        }
        val distance = "${current.distance.roundToInt()}m"
        gui.drawString(mc.font, distance, x + ICON_SIZE / 2 - mc.font.width(distance) / 2, y + ICON_SIZE + 3, 0xFFFFFF, true)
        val textX = x + ICON_SIZE + 5
        val name = Component.translatable(current.translation)
        val remaining = ceil((current.ticks - partial).coerceAtLeast(0f) / 20f).toInt()
        val time = "%02d:%02d".format(java.util.Locale.ROOT, remaining / 60, remaining % 60)
        gui.drawString(mc.font, name, textX, current.y - 10, TITLE_COLOR, true)
        val status=if(current.arrived)Component.translatable("hud.$MOD_ID.arrived") else if(current.ongoing)Component.translatable("hud.$MOD_ID.in_progress",time) else Component.translatable("hud.$MOD_ID.arrival_countdown", time)
        gui.drawString(mc.font, status, textX, current.y + 2, 0xDDE1E5, true)
    }

}
