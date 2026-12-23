package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.AbstractHellpodEntity
import com.example.sbwhelldiver.entity.HmgEmplacementEntity
import com.example.sbwhelldiver.entity.FrvEntity
import com.example.sbwhelldiver.entity.BastionEntity
import com.example.sbwhelldiver.entity.PatriotEntity
import com.example.sbwhelldiver.entity.EmplacementAimMath
import com.example.sbwhelldiver.network.BeaconNetwork
import com.example.sbwhelldiver.network.FrvWindowAimPacket
import com.example.sbwhelldiver.compat.TaczShieldAim
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import net.minecraftforge.fml.ModList
import com.example.sbwhelldiver.network.HmgInputPacket
import com.atsuishio.superbwarfare.client.animation.AnimationPlayType
import com.atsuishio.superbwarfare.event.ClientEventHandler
import com.atsuishio.superbwarfare.init.ModKeyMappings
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.client.event.InputEvent
import net.minecraftforge.client.event.RenderGuiOverlayEvent
import net.minecraftforge.client.event.RenderHandEvent
import net.minecraftforge.client.event.ViewportEvent
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay
import net.minecraftforge.client.settings.IKeyConflictContext
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector4f
import net.minecraftforge.client.event.RenderLevelStageEvent
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.lwjgl.glfw.GLFW
import java.util.WeakHashMap
import kotlin.math.*

@Mod.EventBusSubscriber(modid=MOD_ID,value=[Dist.CLIENT])
object HmgClient {
    val frvFireRateKey = KeyMapping("key.sbw_helldiver.frv_fire_rate", object : IKeyConflictContext {
        override fun isActive() = Minecraft.getInstance().screen == null && mountedFrv() != null
        override fun conflicts(other: IKeyConflictContext) = other === this
    }, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, "key.categories.sbw_helldiver")
    private var changeFrvRate = false
    private class Effects { var serial=0;var feeding=false;var caseSerial=-1;var mountPose=0 }
    private val states=WeakHashMap<HmgEmplacementEntity,Effects>()
    private var wasOperating = false
    private var wasFrv = false
    private var projectedId=-1
    private var projectedX=0.0
    private var projectedY=0.0

    fun mounted()=Minecraft.getInstance().player?.vehicle as? HmgEmplacementEntity
    fun mountedFrv(): FrvEntity? {
        val player = Minecraft.getInstance().player ?: return null
        return (player.vehicle as? FrvEntity)?.takeIf { !it.isWreck && it.isGunner(player) }
    }

    private var pendingUpshift: VehicleEntity? = null
    private var pendingDownshift: VehicleEntity? = null
    private fun bastion() = Minecraft.getInstance().player?.vehicle as? BastionEntity
    private fun tankSeat() = bastion()?.getSeatIndex(Minecraft.getInstance().player) ?: -1
    private var pendingStomp: PatriotEntity? = null
    private fun walker() = Minecraft.getInstance().player?.vehicle as? PatriotEntity
    private fun operating() = walker() != null || mounted() != null || mountedFrv() != null || tankSeat() in 0..1

    fun aiming(): Boolean {
        val mc=Minecraft.getInstance()
        if (!operating() || mc.screen != null) return false
        if (mountedFrv() == null) (GrenadierClientScene.aimOverride() ?: HmgClientScene.aimOverride())?.let { return it }
        if (!mc.mouseHandler.isMouseGrabbed) return false
        if (mountedFrv() != null) return ClientEventHandler.zoomVehicle || physicalKeyDown(mc, ModKeyMappings.HOLD_ZOOM)
        return GLFW.glfwGetMouseButton(mc.window.window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS
    }
    private fun physicalKeyDown(mc: Minecraft, mapping: KeyMapping): Boolean {
        val key = mapping.key
        if (mapping.isUnbound) return false
        return when {
            key.type == InputConstants.Type.MOUSE -> GLFW.glfwGetMouseButton(mc.window.window, key.value) == GLFW.GLFW_PRESS
            key.type == InputConstants.Type.KEYSYM -> InputConstants.isKeyDown(mc.window.window, key.value)
            else -> mapping.isDown
        }
    }

    private fun updatePassengerAim() {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val frv = player.vehicle as? FrvEntity
        val tank = bastion()
        if (tank == null && (frv == null || frv.windowSide(player) == 0)) return
        val stack = player.mainHandItem
        val aiming = mc.screen == null && mc.mouseHandler.isMouseGrabbed && when {
            stack.item is GunItem -> ClientEventHandler.zoom
            ModList.get().isLoaded("tacz") && TaczShieldAim.isGun(stack) -> TaczDirectionalShield.aiming(player)
            else -> false
        }
        if (tank != null) {
            tank.updateCabinView(player, mc.options.cameraType.isFirstPerson)
            if (tank.hatchInput(player, aiming))
                BeaconNetwork.CHANNEL.sendToServer(FrvWindowAimPacket(tank.id, aiming))
        } else if (frv != null && frv.setWindowAimInput(player, aiming)) {
            BeaconNetwork.CHANNEL.sendToServer(FrvWindowAimPacket(frv.id, aiming))
        }
    }

    // Only a new gameplay press can start a weapon. Polling can only stop it.
    private var inputSuit: PatriotEntity? = null
    private var leftHeld = false
    private var rightHeld = false

    private fun clearTriggers() {
        leftHeld = false
        rightHeld = false
        pendingStomp = null
    }

    private fun canControl(mc: Minecraft) = mc.screen == null && mc.overlay == null &&
        !mc.isPaused && mc.isWindowActive && mc.mouseHandler.isMouseGrabbed &&
        mc.player?.let { it.isAlive && !it.isSpectator } == true

    @SubscribeEvent
    fun onScreenOpening(event: net.minecraftforge.client.event.ScreenEvent.Opening) = clearTriggers()

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun mechMouse(event: InputEvent.MouseButton.Pre) {
        val suit = walker() ?: return
        val down = event.action == GLFW.GLFW_PRESS && inputSuit === suit &&
            suit.operational && canControl(Minecraft.getInstance())
        when (event.button) {
            GLFW.GLFW_MOUSE_BUTTON_LEFT -> leftHeld = down
            GLFW.GLFW_MOUSE_BUTTON_RIGHT -> rightHeld = down
        }
    }

    private fun updateTriggers(mc: Minecraft) {
        val suit = walker()
        if (inputSuit !== suit) {
            clearTriggers()
            inputSuit = suit
        }
        if (suit == null || !suit.operational || !canControl(mc)) return clearTriggers()
        val window = mc.window.window
        if (GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_RELEASE) leftHeld = false
        if (GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_RELEASE) rightHeld = false
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    fun passengerAimMouse(event: InputEvent.MouseButton.Pre) {
        updatePassengerAim()
        if (Minecraft.getInstance().options.keyUse.matchesMouse(event.button))
            stormTrigger(event.action == GLFW.GLFW_PRESS)
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun passengerAimMousePost(event: InputEvent.MouseButton.Post) = updatePassengerAim()

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun passengerAimKey(event: InputEvent.Key) {
        updatePassengerAim()
        val mc = Minecraft.getInstance()
        val mech = walker()
        if (mech != null && mc.screen == null && mc.mouseHandler.isMouseGrabbed &&
            mc.options.keySwapOffhand.matches(event.key,event.scanCode)) {
            // Consume vanilla swap clicks, including keyboard repeat, only while piloting.
            while (mc.options.keySwapOffhand.consumeClick()) { }
            if (event.action == GLFW.GLFW_PRESS && mech.operational) pendingStomp = mech
            return
        }
        if (event.action == GLFW.GLFW_REPEAT) return
        if (mc.options.keyUse.matches(event.key,event.scanCode))
            stormTrigger(event.action == GLFW.GLFW_PRESS)
        if (event.key == GLFW.GLFW_KEY_R && event.action == GLFW.GLFW_PRESS)
            stormTrigger(physicalKeyDown(mc,mc.options.keyUse), true)
    }

    // Polling alone would miss a release followed by a press in the same tick.
    private fun stormTrigger(held: Boolean, reload: Boolean = false) {
        val tank = bastion()?.takeIf { it.storm && tankSeat() == 1 } ?: return
        val mc = Minecraft.getInstance()
        if (mc.screen != null || !mc.mouseHandler.isMouseGrabbed) return
        BeaconNetwork.CHANNEL.sendToServer(HmgInputPacket(tank.id,0f,0f,
            physicalKeyDown(mc,mc.options.keyAttack),Vec3.ZERO,reload,held))
    }

    private var smokeHeld = false

    private fun frvOpticActive() = Minecraft.getInstance().options.cameraType.isFirstPerson && aiming()

    private fun gearVehicle(mc: Minecraft): VehicleEntity? {
        if (mc.screen != null || !mc.mouseHandler.isMouseGrabbed ||
            GLFW.glfwGetWindowAttrib(mc.window.window, GLFW.GLFW_FOCUSED) != GLFW.GLFW_TRUE
        ) return null
        val player = mc.player ?: return null
        if (!FrvEntity.isDriving(player)) return null
        return (player.vehicle as? VehicleEntity)?.takeUnless { it.isWreck }
    }

    @SubscribeEvent
    fun gearKey(event: InputEvent.Key) {
        val mc = Minecraft.getInstance()
        val upshift = event.key == GLFW.GLFW_KEY_LEFT_SHIFT
        if (!upshift && event.key != GLFW.GLFW_KEY_LEFT_CONTROL) {
            val vehicle = pendingUpshift ?: return
            // Superb Warfare uses the hotbar bindings for its numbered seats.
            if (event.action != GLFW.GLFW_RELEASE &&
                (0 until minOf(vehicle.maxPassengers, mc.options.keyHotbarSlots.size)).any {
                    mc.options.keyHotbarSlots[it].matches(event.key, event.scanCode)
                }
            ) pendingUpshift = null
            return
        }

        when (event.action) {
            GLFW.GLFW_PRESS -> {
                val vehicle = gearVehicle(mc)
                if (upshift) pendingUpshift = vehicle else pendingDownshift = vehicle
            }
            GLFW.GLFW_RELEASE -> {
                val pending = if (upshift) pendingUpshift else pendingDownshift
                if (upshift) pendingUpshift = null else pendingDownshift = null
                if (pending != null && pending === gearVehicle(mc)) {
                    BeaconNetwork.CHANNEL.sendToServer(
                        HmgInputPacket(pending.id, 0f, 0f, false, Vec3.ZERO, upshift, !upshift)
                    )
                }
            }
        }
    }

    @SubscribeEvent
    fun fireRateKey(event: InputEvent.Key) {
        if (event.action == GLFW.GLFW_PRESS && frvFireRateKey.keyConflictContext.isActive &&
            frvFireRateKey.matches(event.key, event.scanCode)) changeFrvRate = true
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    fun interaction(event: InputEvent.InteractionKeyMappingTriggered) {
        if (!operating() && !HmgClientScene.enabled && !(FrvEntity.isDriving(Minecraft.getInstance().player) &&
            (event.isAttack || event.isUseItem))) return
        event.isCanceled = true
        event.setSwingHand(false)
    }
    @SubscribeEvent fun hand(event: RenderHandEvent) { if(operating())event.isCanceled=true }
    @SubscribeEvent
    fun fov(event: ViewportEvent.ComputeFov) {
        val frv = mountedFrv()
        if (frv != null) {
            // Superb Warfare applies the same zoom once its input handler sets the vehicle flag.
            if (!ClientEventHandler.zoomVehicle && frvOpticActive()) {
                event.fov /= frv.getDefaultZoom(Minecraft.getInstance().player)
            }
            return
        }
        val pod = mounted() ?: return
        if (aiming()) {
            event.fov = Math.toDegrees(2.0 * atan(tan(Math.toRadians(event.fov) * .5) / pod.aimZoom))
        }
    }
    @SubscribeEvent fun tick(event: net.minecraftforge.event.TickEvent.ClientTickEvent) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return
        updatePassengerAim()
        val mc=Minecraft.getInstance();val pod=mounted()
        if (FrvEntity.blocksHeldItems(mc.player)) {
            ClientEventHandler.zoom = false
            ClientEventHandler.holdingFireKey = false
        }
        val frv = mountedFrv()
        val optic = frv != null && !frv.gunReloading && frvOpticActive()
        val fire = mc.screen == null && (GrenadierClientScene.fireOverride() ?: HmgClientScene.fireOverride() ?:
            (mc.mouseHandler.isMouseGrabbed && GLFW.glfwGetMouseButton(mc.window.window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS))
        val tank = bastion()
        val driver = (mc.player?.vehicle as? FrvEntity)?.takeIf { FrvEntity.isDriving(mc.player) }
        val seat = if (driver != null) 0 else tankSeat()
        if (pendingUpshift != null || pendingDownshift != null) {
            val vehicle = gearVehicle(mc)
            if (pendingUpshift !== vehicle) pendingUpshift = null
            if (pendingDownshift !== vehicle) pendingDownshift = null
        }
        updateTriggers(mc)
        walker()?.let {
            BeaconNetwork.CHANNEL.sendToServer(HmgInputPacket(it.id,0f,0f,leftHeld,Vec3.ZERO,
                mc.options.cameraType == net.minecraft.client.CameraType.THIRD_PERSON_BACK,rightHeld,
                stomp = pendingStomp === it && mc.screen == null))
        }
        pendingStomp = null
        val smoke = tank != null && tank.storm && seat == 0 && fire
        if (tank != null && smoke && !smokeHeld)
            BeaconNetwork.CHANNEL.sendToServer(HmgInputPacket(tank.id,0f,0f,true,Vec3.ZERO))
        smokeHeld = smoke
        if (tank != null && seat == 1) {
            val secondary = mc.screen == null && mc.mouseHandler.isMouseGrabbed && physicalKeyDown(mc, mc.options.keyUse)
            BeaconNetwork.CHANNEL.sendToServer(HmgInputPacket(tank.id, 0f, 0f, fire, Vec3.ZERO, false, secondary))
        }
        if (frv != null) {
            val player = mc.player ?: return
            val nativeFire = mc.screen == null && mc.mouseHandler.isMouseGrabbed && physicalKeyDown(mc, ModKeyMappings.FIRE)
            ClientEventHandler.holdFireVehicle = nativeFire && !frv.isFlamer
            val aim = frv.gunnerViewAngles(player, 1f)
            val vehicleDirection = EmplacementAimMath.direction(aim.x, aim.y)
            BeaconNetwork.CHANNEL.sendToServer(HmgInputPacket(frv.id, player.yRot, player.xRot, frv.isFlamer && nativeFire,
                vehicleDirection, changeFrvRate, optic))
        } else if(pod!=null) {
            val player=mc.player ?: return
            val camera=pod.getCameraPosition(1f,player,false,mc.options.cameraType.isFirstPerson)
            // The optical camera follows the actual sight. Mouse input remains an
            // independent desired direction so mechanical lag cannot lock turning.
            val aimDirection=if(pod is com.example.sbwhelldiver.entity.GrenadierBattlementEntity && aiming())player.getViewVector(1f)
                else pod.cameraAimDirection(1f,player,mc.options.cameraType.isFirstPerson)
            val target=traceAim(pod,camera,aimDirection)
            val angles=pod.aimAnglesAt(target)
            BeaconNetwork.CHANNEL.sendToServer(HmgInputPacket(pod.id,angles.x,angles.y,fire,target))
            player.yBodyRot=pod.weaponYaw
        }
        if (frv == null && wasFrv) ClientEventHandler.holdFireVehicle = false
        wasFrv = frv != null
        changeFrvRate = false
        val operatingNow = pod != null || frv != null || seat in 0..1
        if (operatingNow || wasOperating) {
            mc.options.keyAttack.isDown = false
            mc.options.keyUse.isDown = false
        }
        wasOperating = operatingNow
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    fun overlay(event: RenderGuiOverlayEvent.Pre) {
        val id = event.overlay.id
        val isItemBar = id == VanillaGuiOverlay.HOTBAR.id() || id == VanillaGuiOverlay.ITEM_NAME.id() ||
            (id.namespace == MOD_ID && id.path == "beacon_quick_slot")
        val mc = Minecraft.getInstance()
        val survivalBar = id == VanillaGuiOverlay.PLAYER_HEALTH.id() || id == VanillaGuiOverlay.FOOD_LEVEL.id() ||
            id == VanillaGuiOverlay.EXPERIENCE_BAR.id()
        if (survivalBar && (walker() != null || tankSeat() in 0..1 ||
                FrvEntity.isDriving(mc.player) || mountedFrv() != null)) {
            event.isCanceled = true
            return
        }
        if (isItemBar && (walker() != null || tankSeat() in 0..1)) {
            event.isCanceled = true
            return
        }
        if (isItemBar && FrvEntity.isDriving(mc.player)) {
            event.isCanceled = true
            return
        }
        if (!operating()) return
        if(id==VanillaGuiOverlay.CROSSHAIR.id() || id.namespace=="superbwarfare" || id.namespace=="tacz")event.isCanceled=true
    }
    @SubscribeEvent fun hud(event: net.minecraftforge.client.event.RenderGuiEvent.Post) {
        val frv = mountedFrv()
        val pod = mounted()
        val tank = bastion()
        val player = Minecraft.getInstance().player
        val driver = (player?.vehicle as? FrvEntity)?.takeIf { FrvEntity.isDriving(player) }
        if (frv == null && pod == null && tank == null && driver == null && walker() == null) return
        val mc=Minecraft.getInstance();if(mc.options.hideGui)return
        val g=event.guiGraphics;val w=mc.window.guiScaledWidth;val h=mc.window.guiScaledHeight
        walker()?.let {
            BastionHud.draw(g,null,1,w,h,0f,it)
            reticle(g,it.id,w,h,fixedBrackets = true)
            return
        }
        if (tank != null) {
            val seat = tankSeat()
            BastionHud.draw(g,tank.drive,seat,w,h,event.partialTick)
            if (seat == 1) reticle(g,tank.id,w,h,fixedBrackets = true)
        } else if (driver != null) {
            BastionHud.draw(g,driver.drive,0,w,h,0f)
        } else if (frv != null) {
            frvAmmoHud(g, frv, w, h)
            if (!frv.gunReloading) reticle(g, frv.id, w, h, fixedBrackets = true)
        } else if (pod != null) {
            val ammo = Component.translatable("hud.sbw_helldiver.hmg_ammo", pod.ammoRemaining, pod.ammunitionCapacity)
            g.drawString(mc.font, ammo, 12, h-42, 0xfff4e9ca.toInt(), true)
            if (aiming() && (pod !is com.example.sbwhelldiver.entity.GrenadierBattlementEntity || !pod.throughSight())) {
                reticle(g, pod.id, w, h)
            }
        }
    }

    private fun frvAmmoHud(g: GuiGraphics, vehicle: FrvEntity, width: Int, height: Int) {
        val font = Minecraft.getInstance().font
        val color = 0xfff5f5ee.toInt()
        val ammo = if (vehicle.isFlamer) Component.literal("${vehicle.gunAmmo}/${FrvEntity.FUEL_CAPACITY}") else Component.translatable("hud.sbw_helldiver.frv_gun_ammo", vehicle.gunAmmo, vehicle.gunReserve * FrvEntity.BELT_CAPACITY)
        val right = width - 12
        val rowY = height - 42
        g.drawString(font, ammo, right - font.width(ammo), rowY, color, true)
        if (vehicle.gunReloading) {
            val reload = Component.translatable("hud.sbw_helldiver.frv_gun_reload")
            g.drawString(font, reload, right - font.width(reload), rowY - 11, color, true)
        }
        if (vehicle.isFlamer) return
        val bullets = vehicle.gunRateLevel
        val iconX = right - (bullets * 6 - 3)
        repeat(bullets) { index ->
            val x = iconX + index * 6
            val y = rowY + 11
            // Tapered tip, straight case and a separate case rim.
            g.fill(x + 2, y + 1, x + 3, y + 3, 0xc0000000.toInt())
            g.fill(x + 1, y + 3, x + 4, y + 10, 0xc0000000.toInt())
            g.fill(x + 1, y, x + 2, y + 2, color)
            g.fill(x, y + 2, x + 3, y + 7, color)
            g.fill(x, y + 8, x + 3, y + 9, color)
        }
    }
    /** Project each mount's aim point through the rendered camera. */
    @SubscribeEvent fun projectAim(event: RenderLevelStageEvent) {
        if (event.stage != RenderLevelStageEvent.Stage.AFTER_LEVEL || ShaderPackCompat.shadowPass()) return
        projectedId=-1
        val frv = mountedFrv()
        val partial=event.partialTick
        val mc = Minecraft.getInstance()
        val mountId: Int
        val aimPoint: Vec3
        val tank = bastion()
        val tankGunner = tank != null && tankSeat() == 1
        val suit = walker()
        val projectBore = tankGunner && mc.options.cameraType.isFirstPerson
        if (suit != null) {
            mountId = suit.id
            val rocket = leftHeld && inputSuit === suit
            aimPoint = suit.reticlePoint(partial, rocket)
        } else if (tankGunner) {
            mountId = tank.id
            // First person shows barrel alignment without parallax from the offset muzzle.
            aimPoint = if (projectBore) tank.bore(partial) else BastionHud.aim(tank, partial)
        } else if (frv != null) {
            if (frv.gunReloading) return
            mountId = frv.id
            aimPoint = frv.gunReticlePoint(mc.player ?: return, partial, event.camera.position)
        } else {
            val pod = mounted() ?: return
            if (!aiming()) return
            mountId = pod.id
            aimPoint = pod.effectiveAimTarget(pod.nextBarrel, partial)
        }
        val delta = if (projectBore) aimPoint else aimPoint.subtract(event.camera.position)
        val view = Matrix4f().rotationY(Math.PI.toFloat()).rotate(Quaternionf(event.camera.rotation()).conjugate())
        val clip = Matrix4f(event.projectionMatrix).mul(view)
            .transform(Vector4f(delta.x.toFloat(), delta.y.toFloat(), delta.z.toFloat(), if (projectBore) 0f else 1f))
        // Leave this frame unprojected if the aim point or camera matrix is invalid.
        if (!clip.isFinite) return
        val denominator = maxOf(.00001, abs(clip.w.toDouble()))
        var x = clip.x / denominator * mc.window.guiScaledWidth * .5
        var y = -clip.y / denominator * mc.window.guiScaledHeight * .5
        if (clip.w <= 0f) {
            val length = hypot(x, y)
            if (length < .001) {
                x = 1e6
                y = 0.0
            } else {
                x = x / length * 1e6
                y = y / length * 1e6
            }
        }
        projectedX = x
        projectedY = y
        projectedId = mountId
        if (frv == null) HmgClientScene.projected(event, delta, clip, x, y)
    }
    private fun traceAim(pod:HmgEmplacementEntity,start:Vec3,direction:Vec3):Vec3 =
        com.example.sbwhelldiver.entity.EmplacementAimTrace.trace(pod,start,direction)
    private fun reticle(g: GuiGraphics,mountId: Int,w: Int,h: Int,fixedBrackets: Boolean = false) {
        val centerX=w/2;val centerY=h/2
        val radius=minOf(w*.16,h*.16,64.0)
        var dx=if(projectedId==mountId)projectedX else 0.0
        var dy=if(projectedId==mountId)projectedY else 0.0
        val length=hypot(dx,dy)
        if(!fixedBrackets && length>radius) { dx=dx/length*radius;dy=dy/length*radius }
        val spread=if(fixedBrackets)16 else (16.0+minOf(20.0,hypot(dx,dy)*.33)).roundToInt()
        val white=0xfff5f5ee.toInt()
        fun bar(x:Int,y:Int,X:Int,Y:Int) { g.fill(x,y,X,Y,white) }
        bar(centerX-spread-10,centerY,centerX-spread,centerY+1)
        bar(centerX+spread,centerY,centerX+spread+10,centerY+1)
        bar(centerX,centerY,centerX+1,centerY+1)
        // An off-screen FRV impact can project far beyond the GUI integer range.
        if (abs(dx) > w * .5 + 4 || abs(dy) > h * .5 + 4) return
        val x=centerX+dx.roundToInt();val y=centerY+dy.roundToInt()
        ring(g,x,y,white)
    }
    private fun ring(g:GuiGraphics,x:Int,y:Int,color:Int) {
        // Seven pixels across, one pixel stroke, fully hollow. No inner fill or shadow ring.
        for(dy in -3..3) {
            if(abs(dy)==3)g.fill(x-1,y+dy,x+2,y+dy+1,color)
            else {
                val dx=if(abs(dy)==2)2 else 3
                g.fill(x-dx,y+dy,x-dx+1,y+dy+1,color)
                g.fill(x+dx,y+dy,x+dx+1,y+dy+1,color)
            }
        }
    }
    fun tickEffects(pod:HmgEmplacementEntity) {
        val state=states.getOrPut(pod){Effects().also{it.serial=pod.shotSerial}}
        if(pod is com.example.sbwhelldiver.entity.GrenadierBattlementEntity) {
            val ctx=pod.getAnimationInstance()?.context
            if(pod.phase!=AbstractHellpodEntity.Phase.ACTIVE) {
                ctx?.stopAnimation("animation.grenadier.fire",0);state.serial=pod.shotSerial;return
            }
            if(pod.shotSerial!=state.serial) {
                ctx?.let {AnimationTiming.play(it,"animation.grenadier.fire",AnimationPlayType.PLAY_ONCE_STOP,pod.reloadAge)}
                SoundTimeline.schedule(pod,"animation.grenadier.fire_shot",pod.reloadAge,catchUp=true)
                val tip=pod.muzzlePosition(0);val axis=pod.firingDirection(0)
                repeat(3){pod.level().addParticle(ParticleTypes.SMOKE,tip.x,tip.y,tip.z,axis.x*.1,axis.y*.1+.02,axis.z*.1)}
                Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.FLAME,tip.x,tip.y,tip.z,axis.x*.05,axis.y*.05,axis.z*.05)?.setLifetime(2)
            }
            state.serial=pod.shotSerial;return
        }
        if(pod is com.example.sbwhelldiver.entity.AntiTankEmplacementEntity) {
            val ctx=pod.getAnimationInstance()?.context
            if(pod.phase!=AbstractHellpodEntity.Phase.ACTIVE) {
                ctx?.stopAnimation("animation.at.reload",0);ctx?.stopAnimation("animation.at.fire_recoil",0)
                state.serial=pod.shotSerial;state.feeding=false;return
            }
            if(pod.shotSerial!=state.serial) {
                ctx?.let { AnimationTiming.play(it,"animation.at.fire_recoil",AnimationPlayType.PLAY_ONCE_STOP,pod.reloadAge) }
                SoundTimeline.schedule(pod,"animation.at.fire_shot",pod.reloadAge,catchUp=true)
                val tip=pod.muzzlePosition(0);val axis=pod.firingDirection(0)
                repeat(8){pod.level().addParticle(ParticleTypes.FLAME,tip.x,tip.y,tip.z,axis.x*.18,axis.y*.18,axis.z*.18)}
                repeat(6){pod.level().addParticle(ParticleTypes.SMOKE,tip.x,tip.y,tip.z,axis.x*.12,axis.y*.12+.03,axis.z*.12)}
            }
            if(pod.isMechanicallyFeeding&&!state.feeding) {
                ctx?.let { it.stopAnimation("animation.helldiver.deployed",0);AnimationTiming.play(it,"animation.at.reload",AnimationPlayType.PLAY_ONCE_HOLD,pod.mechanicalFeedAge) }
            }
            if(!pod.isMechanicallyFeeding&&state.feeding)ctx?.let {
                it.stopAnimation("animation.at.reload",0);it.playAnimation("animation.helldiver.deployed",AnimationPlayType.LOOP,0)
            }
            if(pod.shotSerial>0&&pod.reloadAge in 2..4&&state.caseSerial!=pod.shotSerial) {
                val axis=pod.boreDirection();val muzzle=pod.muzzlePosition(0)
                val port=muzzle.subtract(axis.scale(2.25)).add(0.0,.34,0.0)
                pod.level().addParticle(com.example.sbwhelldiver.init.ModParticles.CANNON_CASING.get(),port.x,port.y,port.z,-axis.x*.10,.50,-axis.z*.10)
                state.caseSerial=pod.shotSerial
            }
            state.feeding=pod.isMechanicallyFeeding;state.serial=pod.shotSerial;return
        }
        val ctx=pod.getAnimationInstance()?.context
        val pose=if(pod.phase!=AbstractHellpodEntity.Phase.ACTIVE)0 else if(pod.awaitingFirstMount)1 else if(pod.isFirstMountLevelling)2 else 3
        if(pose!=state.mountPose) {
            listOf("animation.hmg.waiting","animation.hmg.first_mount").forEach {ctx?.stopAnimation(it,0)}
            if(pose>0) {
                ctx?.stopAnimation("animation.helldiver.deployed",0)
                when(pose) {
                    1 -> ctx?.playAnimation("animation.hmg.waiting",AnimationPlayType.LOOP,0)
                    2 -> ctx?.let {AnimationTiming.play(it,"animation.hmg.first_mount",AnimationPlayType.PLAY_ONCE_HOLD,pod.firstMountAge)}
                    3 -> ctx?.playAnimation("animation.helldiver.deployed",AnimationPlayType.LOOP,0)
                }
            }
            state.mountPose=pose
        }
        val delta=(pod.shotSerial-state.serial).coerceIn(0,4)
        repeat(delta) { i ->
            val barrel=(pod.shotSerial-delta+i) and 1
            pod.getAnimationInstance()?.context?.playAnimation(if(barrel==0)"animation.hmg.left_recoil" else "animation.hmg.right_recoil",AnimationPlayType.PLAY_ONCE_STOP,0)
            SoundTimeline.schedule(pod,"animation.hmg.fire_shot")
            val port=pod.casingExitPosition(barrel)
            val velocity=pod.casingEjectionVelocity(barrel).scale(.90+pod.level().random.nextDouble()*.20)
            // The existing larger rifle case is a spinning 3D mesh, not a flat sprite.
            Minecraft.getInstance().particleEngine.createParticle(com.example.sbwhelldiver.init.ModParticles.GATLING_CASING.get(),
                port.x,port.y,port.z,velocity.x,velocity.y,velocity.z)
            val tip=pod.muzzlePosition(barrel);val axis=pod.firingDirection(barrel)
            Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.FLAME,
                tip.x+axis.x*.08,tip.y+axis.y*.08,tip.z+axis.z*.08,
                axis.x*.04,axis.y*.04,axis.z*.04)?.let {flash ->
                flash.scale(.65f);flash.setLifetime(2)
            }
            repeat(2){pod.level().addParticle(ParticleTypes.SMOKE,tip.x,tip.y,tip.z,axis.x*.12,axis.y*.12+.02,axis.z*.12)}
        }
        state.serial=pod.shotSerial
    }
}
