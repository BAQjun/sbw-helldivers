package com.example.sbwhelldiver.item

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.component.CustomData
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.event.tick.PlayerTickEvent
import java.util.WeakHashMap

@EventBusSubscriber(modid = MOD_ID)
object ShieldPackCharge {
    const val CAPACITY = 25f
    const val HIT_DELAY = 60 * 20
    const val BREAK_DELAY = 12 * 20
    const val REGEN_PER_TICK = 25f / 20f
    const val RADIUS = 1.42

    private const val KEY = "PersonalShield"
    private const val SHIELD_SOUND_VOLUME = 0.3f
    private val full = State(CAPACITY, 0L, Vec3.ZERO)
    private val activePacks = WeakHashMap<ServerPlayer, ItemStack>()
    private val nextHitSoundAt = WeakHashMap<ServerPlayer, Long>()

    data class State(val storedHealth: Float, val recoveryAt: Long, val impact: Vec3) {
        val brokenAt get() = if (storedHealth == 0f) recoveryAt - BREAK_DELAY else null
        val hitAt get() = recoveryAt - if (storedHealth == 0f) BREAK_DELAY else HIT_DELAY

        fun health(now: Long): Float = (storedHealth +
            (now - recoveryAt).coerceIn(0L, 20L) * REGEN_PER_TICK).coerceAtMost(CAPACITY)
    }

    fun read(stack: ItemStack): State {
        val data = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return full
        if (!data.contains(KEY, 10)) return full
        val shield = data.getCompound(KEY)
        val health = shield.getFloat("Health").takeIf { it.isFinite() }?.coerceIn(0f, CAPACITY) ?: CAPACITY
        return State(health, shield.getLong("RecoveryAt"),
            Vec3(shield.getDouble("X"), shield.getDouble("Y"), shield.getDouble("Z")))
    }

    fun equipped(player: Player): ItemStack? =
        if (player.isAlive && !player.isSpectator) StratagemBackpacks.equipped(player)?.takeIf { it.item is ShieldPack }
        else null

    fun center(player: Player, partial: Float = 1f): Vec3 =
        player.getPosition(partial).add(0.0, player.bbHeight * 0.53, 0.0)

    fun online(player: ServerPlayer): Boolean {
        val pack = equipped(player) ?: return false
        return read(pack).health(player.serverLevel().server.overworld().gameTime) > 0f
    }

    @SubscribeEvent
    fun tick(event: PlayerTickEvent.Post) {
        val player = event.entity as? ServerPlayer ?: return
        val pack = equipped(player)
        if (pack == null || read(pack).health(player.serverLevel().server.overworld().gameTime) <= 0f) {
            activePacks.remove(player)
            nextHitSoundAt.remove(player)
            return
        }
        if (activePacks[player] !== pack) {
            activePacks[player] = pack
            playSound(player, "sfx_shield_pack_online")
        }
    }

    fun absorb(player: ServerPlayer, amount: Float, point: Vec3?): Boolean {
        if (amount.isNaN() || amount < 0f) return false
        val pack = equipped(player) ?: return false
        val level = player.serverLevel()
        val now = level.server.overworld().gameTime
        val health = read(pack).health(now)
        if (health <= 0f) return false
        if (amount == 0f) return true

        val remaining = (health - amount).coerceAtLeast(0f)
        val broken = remaining == 0f
        val direction = point?.subtract(center(player))?.normalize() ?: Vec3.ZERO
        val data = CompoundTag()
        data.putFloat("Health", remaining)
        data.putLong("RecoveryAt", now + if (broken) BREAK_DELAY else HIT_DELAY)
        data.putDouble("X", direction.x)
        data.putDouble("Y", direction.y)
        data.putDouble("Z", direction.z)
        CustomData.update(DataComponents.CUSTOM_DATA, pack) { it.put(KEY, data) }
        if (broken) {
            activePacks.remove(player)
            nextHitSoundAt.remove(player)
            playSound(player, "sfx_shield_pack_break")
        } else if (now >= (nextHitSoundAt[player] ?: 0L)) {
            nextHitSoundAt[player] = now + 8
            playSound(player, "sfx_shield_pack_hit")
        }
        return true
    }

    private fun playSound(player: ServerPlayer, event: String) {
        val position = center(player)
        val level = player.serverLevel()
        // Each Wwise random container chooses a clip independently. The manifest stores the layer gains.
        for (key in listOf(event, "${event}_layer")) {
            val sound = ModSounds.EVENTS.getValue(key).get()
            level.playSound(null, position.x, position.y, position.z, sound, SoundSource.PLAYERS, SHIELD_SOUND_VOLUME, 1f)
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun hurt(event: LivingIncomingDamageEvent) {
        val player = event.entity as? ServerPlayer ?: return
        if (com.example.sbwhelldiver.entity.SentryExplosion.bypassesShields(event.source)) return
        if (player.abilities.invulnerable || event.source.`is`(DamageTypeTags.BYPASSES_INVULNERABILITY) || event.amount <= 0f) return
        if (absorb(player, event.amount, event.source.sourcePosition)) event.isCanceled = true
    }
}
