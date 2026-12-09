package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.ArmedHellbombBackpackEntity
import com.example.sbwhelldiver.entity.HellbombAudio
import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.item.HellbombBackpack
import com.example.sbwhelldiver.item.StratagemBackpacks
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.phys.Vec3
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.event.TickEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod.EventBusSubscriber
import java.util.UUID

@EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object HellbombBackpackAudio {
    private const val HANDOFF_GRACE_TICKS = 8
    private var world: ClientLevel? = null
    private val active = mutableMapOf<UUID, Alarm>()

    @SubscribeEvent
    fun tick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) return
        val mc = Minecraft.getInstance()
        val level = mc.level
        if (level !== world) {
            active.values.forEach { alarm -> alarm.sounds.forEach(mc.soundManager::stop) }
            active.clear()
            world = level
        }
        val camera = mc.cameraEntity ?: return
        if (level == null) return
        val now = level.gameTime
        active.entries.removeIf { it.value.deadline <= now }

        fun follow(id: UUID?, deadline: Long, position: Vec3) {
            val elapsed = HellbombBackpack.FUSE_TICKS - (deadline - now)
            if (id == null || deadline <= now || elapsed < HellbombAudio.PACK_ALARM_START_TICK) return
            val alarm = active.getOrPut(id) {
                Alarm(deadline, position, now).also { it.sounds.forEach(mc.soundManager::play) }
            }
            alarm.position = position
            alarm.seenAt = now
        }

        for (player in level.players()) {
            if (!player.isAlive || player.distanceToSqr(camera) > 64.0 * 64.0) continue
            val stack = StratagemBackpacks.equipped(player) ?: continue
            if (stack.item !is HellbombBackpack) continue
            follow(HellbombBackpack.alarmId(stack), HellbombBackpack.deadline(stack), player.position().add(0.0, 1.0, 0.0))
        }
        // Prefer the thrown pack if both representations are still visible during the handoff.
        for (pack in level.getEntitiesOfClass(ArmedHellbombBackpackEntity::class.java, camera.boundingBox.inflate(64.0))) {
            follow(pack.alarmId, pack.fuseEnd, pack.position().add(0.0, .3, 0.0))
        }
    }

    private class Alarm(val deadline: Long, var position: Vec3, var seenAt: Long) {
        val sounds = listOf(AlarmSound(this, "pack_alarm_tone"), AlarmSound(this, "pack_alarm_swell"))
    }

    private class AlarmSound(private val alarm: Alarm, key: String) : AbstractTickableSoundInstance(
        ModSounds.EVENTS.getValue("sfx_hellbomb_$key").get(), SoundSource.PLAYERS, RandomSource.create()
    ) {
        init { moveToPack() }

        private fun moveToPack() {
            x = alarm.position.x
            y = alarm.position.y
            z = alarm.position.z
        }

        override fun tick() {
            val now = Minecraft.getInstance().level?.gameTime
            if (now == null || now >= alarm.deadline) {
                stop()
                return
            }
            // Bridge the gap between the equipment update and the new entity arriving.
            volume = if (now - alarm.seenAt <= HANDOFF_GRACE_TICKS) 1f else 0f
            moveToPack()
        }
    }
}
