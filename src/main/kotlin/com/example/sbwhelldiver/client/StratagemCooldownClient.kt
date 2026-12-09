package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.network.CooldownSnapshotPacket
import com.example.sbwhelldiver.stratagem.CallPhase
import com.example.sbwhelldiver.stratagem.StratagemDefinition
import com.example.sbwhelldiver.stratagem.Stratagems
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.neoforged.api.distmarker.Dist
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.common.Mod
import kotlin.math.ceil

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object StratagemCooldownClient : ResourceManagerReloadListener {
    data class Visual(val phase: CallPhase = CallPhase.READY, val start: Long = 0, val end: Long = 0,
                      val remaining: Int = -1, val rearming: Boolean = false, val blocked: Boolean = false, val reason:String?=null) {
        fun progress(now: Double) = if (end <= start) 1.0 else ((now - start) / (end - start)).coerceIn(0.0, 1.0)
    }
    private var data = CompoundTag()
    private var serverTime = 0L
    private var localTime = 0L
    private val grey = mutableMapOf<ResourceLocation, ResourceLocation>()
    private var entries = emptyMap<String, CompoundTag>()
    fun receive(packet: CooldownSnapshotPacket) {
        data = packet.state; serverTime = packet.serverTime
        entries = data.getList("Entries", Tag.TAG_COMPOUND.toInt()).associate { raw -> val e = raw as CompoundTag; e.getString("Id") to e }
        localTime = Minecraft.getInstance().level?.gameTime ?: 0
    }
    @SubscribeEvent fun logout(event: ClientPlayerNetworkEvent.LoggingOut) { data = CompoundTag(); entries = emptyMap(); serverTime = 0; localTime = 0 }
    fun commands(loadout: List<StratagemDefinition?>):List<StratagemDefinition?> {
        val stage=StratagemClient.destroyerStage
        val task=when(stage){1->Stratagems.destroyerDirection;2->Stratagems.destroyerManage;else->null}
        val base=Stratagems.commands(loadout,
        !data.getList("EquippedEagles", Tag.TAG_STRING.toInt()).isEmpty() || loadout.any { it?.id?.startsWith("eagle_") == true })
        val all=if(DestroyerClient.equipped && Stratagems.destroyerCall !in base)listOf(Stratagems.destroyerCall)+base else base
        if(stage==3)return all.flatMap{if(it==Stratagems.destroyerCall)Stratagems.destroyerDurations else listOf(it)}
        return if(task==null)all else all.map{if(it==Stratagems.destroyerCall)task else it}
    }
    fun now(partial: Float = 0f) = serverTime + ((Minecraft.getInstance().level?.gameTime ?: localTime) - localTime).toDouble() + partial
    private fun equipmentMachine(def:StratagemDefinition)=if(def==Stratagems.equipmentDeployment && visual(def.id).phase==CallPhase.ARRIVING)
        com.example.sbwhelldiver.survival.MachineDeployment.entries.firstOrNull{it.id==entries[def.id]?.getString("EquipmentMachine")} else null
    fun displayName(def:StratagemDefinition):Component {
        if(def.id.startsWith("destroyer_duration_")){
            val minutes=def.id.substringAfterLast('_').toInt()
            return Component.translatable("hud.sbw_helldiver.destroyer_duration",minutes,DestroyerClient.calls(minutes))
        }
        return Component.translatable(equipmentMachine(def)?.translation?:def.translation)
    }
    fun visual(id: String, partial: Float = 0f): Visual {
        if(Minecraft.getInstance().level?.let{!Stratagems.dimensionAllowed(it.dimension().location().toString())}==true)
            return Visual(blocked=true,reason="dimension_unavailable")
        if((com.example.sbwhelldiver.config.StratagemCooldownConfig.hasPurchasedUses(id) || id == "eagle_rearm" || Stratagems.definitions.any { it.id == id }) && !DestroyerClient.available())return Visual(blocked=true,reason="destroyer_unavailable")
        if(id=="call_super_destroyer"&&DestroyerClient.transitionEnd>DestroyerClient.now(partial))return Visual(CallPhase.ARRIVING,DestroyerClient.transitionEnd-60,DestroyerClient.transitionEnd,blocked=true,reason="destroyer_warping")
        if (id == "call_super_destroyer") {
            if (!DestroyerClient.canCall() && !DestroyerClient.hasShip) {
                return Visual(blocked = true, reason = "destroyer_needs_resupply")
            }
            return Visual()
        }
        if (id.startsWith("destroyer_duration_")) {
            val minutes = id.substringAfterLast('_').toInt()
            if (DestroyerClient.calls(minutes) == 0) {
                return Visual(blocked = true, reason = "destroyer_needs_resupply")
            }
            return Visual()
        }
        if(id.startsWith("destroyer_"))return Visual()
        val time = now(partial)
        val e = entries[id]
        val enabled=data.contains("Enabled") && data.getBoolean("Enabled")
        val activityStart=if(e?.contains("ActivityStart")==true)e.getLong("ActivityStart") else -1L
        val finished=if(e?.contains("ActivityFinished")==true)e.getLong("ActivityFinished") else -1L
        val activity=com.example.sbwhelldiver.stratagem.CallStatus.activityPhase(activityStart,finished,time)
        if(activity!=null)
            return Visual(activity,activityStart,if(finished<0)e!!.getLong("ActivityEnd") else finished,
                e!!.getInt("Remaining"),blocked=enabled && e.getInt("Phase")!=CallPhase.READY.ordinal)
        if(id==Stratagems.equipmentDeployment.id && e?.getInt("Phase")==CallPhase.ARRIVING.ordinal && e.getLong("End")>time)
            return Visual(CallPhase.ARRIVING,e.getLong("Start"),e.getLong("End"),blocked=true)
        if (!enabled && !com.example.sbwhelldiver.config.StratagemCooldownConfig.hasPurchasedUses(id)) return Visual()
        val eagle = id.startsWith("eagle_")
        if (eagle && data.getLong("RearmEnd") > time) return Visual(CallPhase.COOLDOWN, data.getLong("RearmStart"), data.getLong("RearmEnd"), e?.getInt("Remaining") ?: -1, true, true)
        if (id == "eagle_rearm") return Visual()
        val remaining = e?.getInt("Remaining") ?: if(com.example.sbwhelldiver.config.StratagemCooldownConfig.hasPurchasedUses(id))0 else -1
        val phase = e?.let { CallPhase.entries.getOrElse(it.getInt("Phase")) { CallPhase.READY } } ?: CallPhase.READY
        val end = e?.getLong("End") ?: 0
        if (phase == CallPhase.THROWN) return Visual(phase, remaining = remaining, blocked = true)
        if (phase == CallPhase.ARRIVING && end > time) return Visual(phase, e!!.getLong("Start"), end, remaining, blocked = true)
        if (eagle && data.getLong("TurnaroundEnd") > time) return Visual(CallPhase.COOLDOWN, data.getLong("TurnaroundStart"), data.getLong("TurnaroundEnd"), remaining, blocked = true)
        if (phase == CallPhase.COOLDOWN && end > time) return Visual(phase, e!!.getLong("Start"), end, remaining, blocked = true)
        val otherEagleInFlight = eagle && entries.values.any { n ->
            n.getString("Id").startsWith("eagle_") && (n.getInt("Phase") == CallPhase.THROWN.ordinal ||
                n.getInt("Phase") == CallPhase.ARRIVING.ordinal && n.getLong("End") > time)
        }
        return Visual(remaining = remaining, blocked = remaining == 0 || otherEagleInFlight)
    }
    fun automaticNotice(id: String, partial: Float = 0f): Boolean {
        val v = visual(id, partial)
        return v.phase == CallPhase.THROWN || v.phase == CallPhase.ARRIVING || v.phase == CallPhase.ACTIVE || v.phase == CallPhase.ARRIVED ||
            v.phase == CallPhase.COOLDOWN && v.end - now(partial) in 0.0..60.0 && (v.remaining != 0 || v.rearming)
    }
    fun remainingUses(id: String) = entries[id]?.getInt("Remaining") ?: if(com.example.sbwhelldiver.config.StratagemCooldownConfig.hasPurchasedUses(id)) 0 else -1
    fun available(id: String) = !visual(id).blocked && (id != "eagle_rearm" || !data.contains("Enabled") || data.getBoolean("Enabled"))
    fun text(v: Visual, partial: Float): Component? {
        val key = when {
            v.reason!=null -> v.reason
            v.rearming -> "rearming"
            v.phase == CallPhase.ACTIVE -> "in_progress"
            v.phase == CallPhase.ARRIVED -> "arrived"
            v.phase == CallPhase.ARRIVING -> "arrival"
            v.phase == CallPhase.COOLDOWN -> "cooldown"
            v.phase == CallPhase.THROWN -> "waiting_beacon"
            v.remaining == 0 -> "no_uses"
            v.blocked -> "eagle_busy"
            else -> return null
        }
        val seconds = ceil((v.end - now(partial)).coerceAtLeast(0.0) / 20.0).toInt()
        return Component.translatable("hud.sbw_helldiver.$key", "%02d:%02d".format(seconds / 60, seconds % 60))
    }
    fun availableIcon(def: StratagemDefinition): ResourceLocation? {
        val icon = equipmentMachine(def)?.icon ?: def.icon
        return icon.takeIf { Minecraft.getInstance().resourceManager.getResource(it).isPresent }
    }

    fun drawIcon(gui: GuiGraphics, def: StratagemDefinition, x: Int, y: Int, partial: Float) {
        val icon = availableIcon(def) ?: return
        val v = visual(def.id, partial)
        val gray = grey[icon] ?: icon
        val arrival = v.phase == CallPhase.ARRIVING
        val cooling = v.phase == CallPhase.COOLDOWN
        val base = if (arrival || !v.blocked && v.phase !in listOf(CallPhase.ACTIVE,CallPhase.ARRIVED)) icon else gray
        gui.blit(base, x, y, 26, 26, 0f, 0f, 64, 64, 64, 64)
        if (arrival || cooling && (v.remaining != 0 || v.rearming)) {
            val h = (v.progress(now(partial)) * 26).toInt().coerceIn(0,26)
            if (h > 0) gui.blit(if (arrival) gray else icon, x, y, 26, h, 0f, 0f, 64, (h * 64f / 26).toInt(), 64, 64)
        }
    }
    override fun onResourceManagerReload(manager: ResourceManager) {
        val textures = Minecraft.getInstance().textureManager
        grey.values.forEach(textures::release); grey.clear()
        for (def in Stratagems.definitions + listOf(Stratagems.resupply,Stratagems.hellbomb,Stratagems.equipmentDeployment,Stratagems.eagleRearm,Stratagems.destroyerCall,Stratagems.destroyerDirection,Stratagems.destroyerManage)+Stratagems.destroyerDurations) {
            val resource = manager.getResource(def.icon).orElse(null) ?: continue
            val pixels = resource.open().use(NativeImage::read)
            // Native icons encode category and ammunition as two independent masks.
            // Recover their combined coverage so both silhouettes become white.
            fun rgb(c: Int) = doubleArrayOf((c and 255).toDouble(), (c ushr 8 and 255).toDouble(), (c ushr 16 and 255).toDouble())
            val background = rgb(pixels.getPixelRGBA(0, 0))
            val category = rgb(pixels.getPixelRGBA(1, 1))
            var brightest = pixels.getPixelRGBA(0, 0)
            var brightness = -1.0
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val c = pixels.getPixelRGBA(x, y)
                val v = rgb(c)
                val l = v[0] * .2126 + v[1] * .7152 + v[2] * .0722
                if (c ushr 24 != 0 && l > brightness) { brightest = c; brightness = l }
            }
            val artwork = rgb(brightest)
            val a = DoubleArray(3) { category[it] - background[it] }
            val b = DoubleArray(3) { artwork[it] - background[it] }
            fun dot(v: DoubleArray, w: DoubleArray) = v.indices.sumOf { v[it] * w[it] }
            val aa = dot(a, a); val ab = dot(a, b); val bb = dot(b, b)
            val determinant = aa * bb - ab * ab
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val c = pixels.getPixelRGBA(x, y)
                val v = rgb(c)
                val delta = DoubleArray(3) { v[it] - background[it] }
                val coverage = if (determinant > 1.0)
                    ((dot(delta, a) * (bb - ab) + dot(delta, b) * (aa - ab)) / determinant).coerceIn(0.0, 1.0)
                else (dot(delta, b) / bb.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
                val value = (96 + 159 * coverage).toInt().coerceIn(96, 255)
                pixels.setPixelRGBA(x, y, (c and -0x1000000) or value or (value shl 8) or (value shl 16))
            }
            val id = ResourceLocation.fromNamespaceAndPath(MOD_ID,"dynamic/cooldowns/${def.id}")
            textures.register(id, DynamicTexture(pixels)); grey[def.icon] = id
        }
    }
}
