package com.example.sbwhelldiver.item

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.ArmedHellbombBackpackEntity
import com.example.sbwhelldiver.entity.HellbombAudio
import com.example.sbwhelldiver.entity.SentryExplosion
import com.example.sbwhelldiver.init.ModEntities
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.UUID
import java.util.function.Consumer
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent
import net.neoforged.bus.api.EventPriority
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.tick.PlayerTickEvent
import net.neoforged.fml.common.EventBusSubscriber

open class HellbombBackpack(properties: Properties) : BackpackStratagemItem(properties) {
    override fun initializeClient(consumer: Consumer<net.neoforged.neoforge.client.extensions.common.IClientItemExtensions>) {
        consumer.accept(object : net.neoforged.neoforge.client.extensions.common.IClientItemExtensions {
            override fun getCustomRenderer() = com.example.sbwhelldiver.client.HellbombBackpackVisual.itemRenderer
        })
    }

    override fun inventoryTick(stack: ItemStack, level: Level, entity: Entity, slot: Int, selected: Boolean) {
        val player = entity as? ServerPlayer ?: return
        if (armed(stack) && StratagemBackpacks.equipped(player) !== stack) throwPack(player, stack)
    }

    companion object {
        const val FUSE_TICKS = 200
        private const val DEADLINE = "HellbombFuseEnd"
        private const val ALARM_ID = "HellbombAlarmId"

        fun deadline(stack: ItemStack): Long = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)?.copyTag()?.getLong(DEADLINE) ?: 0L
        fun armed(stack: ItemStack) = stack.item is HellbombBackpack && deadline(stack) > 0

        fun alarmId(stack: ItemStack): UUID? =
            stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)?.copyTag()
                ?.takeIf { it.hasUUID(ALARM_ID) }?.getUUID(ALARM_ID)

        fun arm(stack: ItemStack, deadline: Long, alarmId: UUID) {
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, stack) {
                it.putLong(DEADLINE, deadline)
                it.putUUID(ALARM_ID, alarmId)
            }
        }

        fun interact(player: ServerPlayer, stack: ItemStack) {
            val now = player.level().gameTime
            if (armed(stack)) {
                if (now + FUSE_TICKS > deadline(stack)) throwPack(player, stack)
                return
            }
            arm(stack, now + FUSE_TICKS, UUID.randomUUID())
            HellbombAudio.packStart(player.serverLevel(), player.position())
            player.displayClientMessage(Component.translatable("message.sbw_helldiver.hellbomb_throw"), true)
            player.inventory.setChanged()
        }

        fun throwPack(player: ServerPlayer, stack: ItemStack): Boolean {
            if (!armed(stack)) return false
            val thrown = spawn(player.serverLevel(), player.position().add(0.0, .9, 0.0),
                player.lookAngle.scale(.55).add(0.0, .15, 0.0), player.yRot, deadline(stack), player, alarmId(stack) ?: UUID.randomUUID())
                ?: return false
            if (StratagemBackpacks.equipped(player) === stack) StratagemBackpacks.remove(player, stack)
            stack.shrink(1)
            player.inventory.setChanged()
            return !thrown.isRemoved
        }

        internal fun spawn(level: ServerLevel, pos: Vec3, velocity: Vec3, yaw: Float, deadline: Long,
                           owner: Entity?, alarmId: UUID): ArmedHellbombBackpackEntity? {
            val pack = ModEntities.ARMED_HELLBOMB_BACKPACK.get().create(level) ?: return null
            pack.moveTo(pos.x, pos.y, pos.z, yaw, 0f)
            pack.deltaMovement = velocity
            pack.initialize(deadline, owner?.uuid, alarmId)
            return pack.takeIf(level::addFreshEntity)
        }
    }
}

@EventBusSubscriber(modid = MOD_ID)
object ArmedHellbombEvents {
    @SubscribeEvent
    fun playerTick(event: PlayerTickEvent.Post) {

        val player = event.entity as? ServerPlayer ?: return
        val cursor = player.containerMenu.carried
        if (HellbombBackpack.armed(cursor)) HellbombBackpack.throwPack(player, cursor)
        if (!player.isAlive) return
        val pack = StratagemBackpacks.equipped(player)?.takeIf(HellbombBackpack::armed) ?: return
        val deadline = HellbombBackpack.deadline(pack)
        val remaining = deadline - player.level().gameTime
        if (remaining > 0) {
            if (HellbombBackpack.alarmId(pack) == null) HellbombBackpack.arm(pack, deadline, UUID.randomUUID())
            HellbombAudio.packTick(player.serverLevel(), player, deadline)
            return
        }
        val level = player.serverLevel()
        val direct = ModEntities.ARMED_HELLBOMB_BACKPACK.get().create(level) ?: return
        val center = player.position().add(0.0, .95, 0.0)
        direct.setPos(center.x, center.y, center.z)
        StratagemBackpacks.remove(player, pack)
        pack.shrink(1)
        // The carrier is an eligible blast target, so use the pack as the direct source.
        SentryExplosion.hellbomb(level, direct, player, center, player.vehicle)
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun death(event: LivingDeathEvent) {
        val player = event.entity as? ServerPlayer ?: return
        val pack = StratagemBackpacks.equipped(player)?.takeIf(HellbombBackpack::armed) ?: return
        HellbombBackpack.throwPack(player, pack)
    }

    @SubscribeEvent
    fun logout(event: PlayerEvent.PlayerLoggedOutEvent) {
        val player = event.entity as? ServerPlayer ?: return
        val pack = StratagemBackpacks.equipped(player)?.takeIf(HellbombBackpack::armed) ?: return
        HellbombBackpack.throwPack(player, pack)
    }

    @SubscribeEvent
    fun dropped(event: EntityJoinLevelEvent) {
        val level = event.level as? ServerLevel ?: return
        val dropped = event.entity as? ItemEntity ?: return
        if (!HellbombBackpack.armed(dropped.item)) return
        if (HellbombBackpack.spawn(level, dropped.position(), dropped.deltaMovement, dropped.yRot,
                HellbombBackpack.deadline(dropped.item), null,
                HellbombBackpack.alarmId(dropped.item) ?: UUID.randomUUID()) != null) {
            dropped.discard()
            event.isCanceled = true
        }
    }
}
