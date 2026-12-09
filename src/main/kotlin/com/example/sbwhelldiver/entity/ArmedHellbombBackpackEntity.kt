package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.item.HellbombBackpack
import com.example.sbwhelldiver.item.StratagemBackpacks
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.level.TicketType
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import java.util.Optional
import java.util.UUID

/** The armed pack keeps the same absolute timer when it leaves or returns to a player's back. */
class ArmedHellbombBackpackEntity(type: EntityType<*>, level: Level) : Entity(type, level) {
    private var owner: UUID? = null
    private var heldChunk: ChunkPos? = null
    val fuseEnd get() = entityData.get(FUSE_END)
    val alarmId: UUID? get() = entityData.get(ALARM_ID).orElse(null)

    fun initialize(deadline: Long, owner: UUID?, alarmId: UUID) {
        entityData.set(FUSE_END, deadline)
        entityData.set(ALARM_ID, Optional.of(alarmId))
        this.owner = owner
    }

    override fun tick() {
        super.tick()
        val level = level() as? ServerLevel ?: return
        if (level.gameTime >= fuseEnd) {
            detonate(level)
            return
        }
        if (!isNoGravity) deltaMovement = deltaMovement.add(0.0, -.04, 0.0)
        move(MoverType.SELF, deltaMovement)
        val friction = if (onGround()) .57 else .96
        deltaMovement = deltaMovement.multiply(friction, if (onGround()) 0.0 else .96, friction)
        HellbombAudio.packTick(level, this, fuseEnd)
        val chunk = chunkPosition()
        if (chunk != heldChunk) {
            releaseChunk()
            level.chunkSource.addRegionTicket(TICKET, chunk, 2, uuid, true)
            heldChunk = chunk
        }
    }

    private fun releaseChunk() {
        val level = level() as? ServerLevel ?: return
        heldChunk?.let { level.chunkSource.removeRegionTicket(TICKET, it, 2, uuid, true) }
        heldChunk = null
    }

    override fun remove(reason: RemovalReason) {
        releaseChunk()
        super.remove(reason)
    }

    override fun isPickable() = !isRemoved
    override fun isPushable() = false

    override fun interact(player: Player, hand: InteractionHand): InteractionResult {
        if (hand != InteractionHand.MAIN_HAND || isRemoved || !player.isAlive || player.isSpectator) return InteractionResult.PASS
        if (player is ServerPlayer) {
            if (player.level().gameTime >= fuseEnd || player.distanceToSqr(this) > 25.0) return InteractionResult.FAIL
            val stack = ItemStack(ModItems.HELLBOMB_BACKPACK.get())
            HellbombBackpack.arm(stack, fuseEnd, alarmId ?: uuid)
            if (!StratagemBackpacks.equipArmedHellbomb(player, stack)) return InteractionResult.FAIL
            discard()
        }
        return InteractionResult.sidedSuccess(level().isClientSide)
    }

    private fun detonate(level: ServerLevel) {
        if (isRemoved) return
        discard()
        SentryExplosion.hellbomb(level, this, owner?.let(level::getEntity), position().add(0.0, .3, 0.0))
    }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(FUSE_END, 0L)
        builder.define(ALARM_ID, Optional.empty())
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        initialize(tag.getLong("FuseEnd"), if (tag.hasUUID("Owner")) tag.getUUID("Owner") else null,
            if (tag.hasUUID("AlarmId")) tag.getUUID("AlarmId") else uuid)
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        tag.putLong("FuseEnd", fuseEnd)
        alarmId?.let { tag.putUUID("AlarmId", it) }
        owner?.let { tag.putUUID("Owner", it) }
    }

    companion object {
        private val ALARM_ID = SynchedEntityData.defineId(ArmedHellbombBackpackEntity::class.java, EntityDataSerializers.OPTIONAL_UUID)
        private val FUSE_END = SynchedEntityData.defineId(ArmedHellbombBackpackEntity::class.java, EntityDataSerializers.LONG)
        private val TICKET = TicketType.create("sbw_armed_hellbomb", Comparator.naturalOrder<UUID>(), 240)
    }
}
