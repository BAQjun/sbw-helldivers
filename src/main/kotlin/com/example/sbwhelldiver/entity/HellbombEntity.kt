package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.init.ModSounds
import com.atsuishio.superbwarfare.network.message.receive.ClientIndicatorMessage
import com.atsuishio.superbwarfare.tools.sendPacket
import com.example.sbwhelldiver.network.BeaconNetwork
import com.example.sbwhelldiver.network.EquipmentTerminalStatePacket
import com.example.sbwhelldiver.survival.EquipmentTerminalAudio
import net.minecraft.core.Holder
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.level.TicketType
import net.minecraft.sounds.SoundSource
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs

class HellbombEntity(type: EntityType<*>, level: Level) : Entity(type, level), HellpodDelivery {
    private var health = MAX_HEALTH
    private var owner: UUID? = null
    private var operator: UUID? = null
    private var token: UUID? = null
    private var sessionEnd = 0L
    private var lastInput = -1L
    private var heldChunk: ChunkPos? = null

    val landed get() = entityData.get(LANDED)
    val fuseEnd get() = entityData.get(FUSE_END)
    val fuseStart get() = entityData.get(FUSE_START)
    val flightLaunch get() = entityData.get(LAUNCH)
    val flightArrival get() = entityData.get(ARRIVAL)
    val landedAt get() = entityData.get(LANDED_AT)
    val terminalReady get() = landed && (landedAt < 0 || level().gameTime >= landedAt + HellpodDeployment.IMPACT_TICKS + DEPLOY_TICKS)
    private val surfaceY get() = entityData.get(SURFACE_Y).toDouble()
    private val startY get() = entityData.get(START_Y).toDouble()
    private val landingY get() = surfaceY - .36
    val acceptingInput get() = terminalReady && fuseEnd == 0L && !isRemoved
    val progress get() = entityData.get(PROGRESS)
    val errorUntil get() = entityData.get(ERROR_UNTIL)
    fun direction(index: Int) = (entityData.get(CODE) shr (index * 2)) and 3

    override fun setDeliveryOwner(owner: UUID?) { this.owner = owner }

    fun finishDeployment() {
        entityData.set(CODE, random.nextInt(1 shl (CODE_LENGTH * 2)))
        entityData.set(LANDED, true)
        isNoGravity = true
        noPhysics = false
    }

    override fun scheduleArrival(surfaceY: Double, arrivalGameTime: Long) {
        entityData.set(SURFACE_Y, surfaceY.toFloat())
        entityData.set(LAUNCH, level().gameTime)
        entityData.set(ARRIVAL, arrivalGameTime)
        entityData.set(START_Y, y.toFloat())
        isNoGravity = true
        noPhysics = true
    }

    fun flightHeight(time: Double): Double =
        HellpodFlight.height(time, flightLaunch, flightArrival, startY, landingY, 16.0)

    fun sampleClientFlight() {
        if (flightArrival < 0L) return
        yo = y
        setPos(x, if (landed) landingY else flightHeight(level().gameTime.toDouble()), z)
    }

    override fun shouldRenderAtSqrDistance(distance: Double) =
        if (!landed) distance < 1024.0 * 1024.0 else super.shouldRenderAtSqrDistance(distance)

    override fun tick() {
        super.tick()
        val level = level() as? ServerLevel ?: return
        if (!landed) {
            if (flightArrival < 0L) return
            HellpodDeployment.fall(this, flightLaunch, flightArrival, landingY, surfaceY,
                height = ::flightHeight,
                brake = {}, landed = {
                    entityData.set(LANDED_AT, level.gameTime)
                    finishDeployment()
                })
            return
        }
        operator?.let { level.getPlayerByUUID(it) as? ServerPlayer }.let { player ->
            if (operator != null && (player == null || !valid(player))) closeTerminal(player)
        }
        if (fuseEnd > 0) {
            if (level.gameTime >= fuseEnd) detonate(level) else {
                keepLoaded(level)
                HellbombAudio.fixedTick(level, this, fuseStart, fuseEnd)
            }
        }
    }

    private fun keepLoaded(level: ServerLevel) {
        if (heldChunk != null) return
        val chunk = chunkPosition()
        level.chunkSource.addRegionTicket(TICKET, chunk, 2, uuid)
        heldChunk = chunk
    }

    override fun remove(reason: RemovalReason) {
        val level = level() as? ServerLevel
        heldChunk?.let { level?.chunkSource?.removeRegionTicket(TICKET, it, 2, uuid) }
        heldChunk = null
        super.remove(reason)
    }

    override fun isPickable() = landed && !isRemoved
    override fun isPushable() = false
    override fun canBeCollidedWith() = landed && !isRemoved

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        if (level().isClientSide || !landed || isRemoved || !amount.isFinite() || amount <= 0 || isInvulnerableTo(source)) return false
        health -= amount
        val attacker = source.entity as? ServerPlayer
        if (attacker != null) {
            val volume = 0.25f + 2.75f * (amount.coerceAtMost(MAX_HEALTH) / MAX_HEALTH)
            val pitch = 0.9f + random.nextFloat() * 0.1f
            attacker.connection.send(ClientboundSoundPacket(
                Holder.direct(ModSounds.INDICATION_VEHICLE.get()), SoundSource.PLAYERS,
                attacker.x, attacker.eyeY, attacker.z, volume, pitch, level().random.nextLong()
            ))
            attacker.sendPacket(ClientIndicatorMessage(3, 5))
        }
        if (health <= 0) {
            if (fuseEnd > 0) detonate(level() as ServerLevel) else discard()
        }
        return true
    }

    private fun detonate(level: ServerLevel) {
        if (isRemoved) return
        discard()
        SentryExplosion.hellbomb(level, this, owner?.let(level::getEntity), position().add(0.0, .9, 0.0))
    }

    private fun rotated(vector: Vec3) = vector.yRot(Math.toRadians(-yRot.toDouble()).toFloat())
    fun screenCenter() = position().add(rotated(SCREEN_CENTER.scale(MODEL_SCALE.toDouble())))
        .add(0.0, MODEL_FOOT_Y * (1.0 - MODEL_SCALE), 0.0)
    fun screenNormal() = rotated(Vec3(0.0, 0.0, -1.0))

    private fun lookingAtScreen(player: Player): Boolean {
        val eye = player.eyePosition
        val ray = player.lookAngle
        val normal = screenNormal()
        val center = screenCenter()
        val denominator = ray.dot(normal)
        if (denominator >= -.0001) return false
        val distance = center.subtract(eye).dot(normal) / denominator
        if (distance !in 0.0..5.0) return false
        val hit = eye.add(ray.scale(distance))
        val offset = hit.subtract(center).yRot(Math.toRadians(yRot.toDouble()).toFloat())
        if (abs(offset.x) > SCREEN_WIDTH * MODEL_SCALE / 2 || abs(offset.y) > SCREEN_HEIGHT * MODEL_SCALE / 2) return false
        return level().clip(ClipContext(eye, hit, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).type == HitResult.Type.MISS
    }

    override fun interactAt(player: Player, hit: Vec3, hand: InteractionHand) = interact(player, hand)

    override fun interact(player: Player, hand: InteractionHand): InteractionResult {
        if (hand != InteractionHand.MAIN_HAND || !acceptingInput || !lookingAtScreen(player)) return InteractionResult.PASS
        if (player is ServerPlayer) {
            if (!valid(player) || (operator != null && operator != player.uuid)) return InteractionResult.FAIL
            operator = player.uuid
            token = UUID.randomUUID()
            sessionEnd = level().gameTime + 600
            lastInput = -1L
            entityData.set(PROGRESS, 0)
            entityData.set(ERROR_UNTIL, 0L)
            sendState(player, true)
        }
        return InteractionResult.sidedSuccess(level().isClientSide)
    }

    private fun valid(player: ServerPlayer) = acceptingInput && player.level() === level() && player.isAlive &&
        !player.isSpectator && !player.isPassenger && player.containerMenu === player.inventoryMenu &&
        distanceToSqr(player) < 36 && (operator != player.uuid || level().gameTime <= sessionEnd)

    fun acceptInput(player: ServerPlayer, nonce: UUID, arrow: Int) {
        if (operator != player.uuid || token != nonce || !valid(player)) return
        if (arrow == -1) { closeTerminal(player); return }
        val now = level().gameTime
        if (arrow !in 0..3 || lastInput == now) return
        lastInput = now
        sessionEnd = now + 600
        if (arrow != direction(progress)) {
            entityData.set(PROGRESS, 0)
            entityData.set(ERROR_UNTIL, now + 8)
            EquipmentTerminalAudio.error(player)
            return
        }
        EquipmentTerminalAudio.input(player)
        entityData.set(ERROR_UNTIL, 0L)
        entityData.set(PROGRESS, progress + 1)
        if (progress == CODE_LENGTH) {
            closeTerminal(player)
            owner = player.uuid
            entityData.set(FUSE_START, now)
            entityData.set(FUSE_END, now + ARMING_TICKS + COUNTDOWN_TICKS)
            keepLoaded(player.serverLevel())
        }
    }

    private fun closeTerminal(player: ServerPlayer?) {
        if (player != null && token != null) sendState(player, false)
        operator = null
        token = null
        entityData.set(PROGRESS, 0)
    }

    private fun sendState(player: ServerPlayer, open: Boolean) {
        val nonce = token ?: return
        BeaconNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with { player },
            EquipmentTerminalStatePacket(id, uuid, nonce, open, -1, "", 0))
    }

    override fun getAddEntityPacket() = net.minecraftforge.network.NetworkHooks.getEntitySpawningPacket(this)

    override fun defineSynchedData() {
        val builder = entityData
        builder.define(LANDED, false)
        builder.define(CODE, 0)
        builder.define(PROGRESS, 0)
        builder.define(FUSE_END, 0L)
        builder.define(FUSE_START, 0L)
        builder.define(LAUNCH, -1L)
        builder.define(ARRIVAL, -1L)
        builder.define(LANDED_AT, -1L)
        builder.define(START_Y, 0f)
        builder.define(SURFACE_Y, 0f)
        builder.define(ERROR_UNTIL, 0L)
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        tag.putBoolean("Landed", landed)
        tag.putInt("Code", entityData.get(CODE))
        tag.putLong("FuseEnd", fuseEnd)
        tag.putFloat("Health", health)
        tag.putLong("FuseStart", fuseStart)
        tag.putLong("Launch", flightLaunch)
        tag.putLong("Arrival", flightArrival)
        tag.putLong("LandedAt", landedAt)
        tag.putDouble("StartY", startY)
        tag.putDouble("SurfaceY", surfaceY)
        owner?.let { tag.putUUID("Owner", it) }
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        entityData.set(LANDED, tag.getBoolean("Landed"))
        entityData.set(CODE, tag.getInt("Code"))
        entityData.set(FUSE_END, tag.getLong("FuseEnd"))
        health = if (tag.contains("Health")) tag.getFloat("Health") else MAX_HEALTH
        // Keep the absolute detonation deadline on worlds saved with the previous fuse.
        val savedFuseStart = if (tag.contains("FuseStart")) tag.getLong("FuseStart")
            else if (fuseEnd > 0L) fuseEnd - ARMING_TICKS - COUNTDOWN_TICKS else 0L
        entityData.set(FUSE_START, savedFuseStart)
        entityData.set(LAUNCH, if (tag.contains("Launch")) tag.getLong("Launch") else -1L)
        entityData.set(ARRIVAL, if (tag.contains("Arrival")) tag.getLong("Arrival") else -1L)
        entityData.set(LANDED_AT, if (tag.contains("LandedAt")) tag.getLong("LandedAt") else -1L)
        entityData.set(START_Y, tag.getDouble("StartY").toFloat())
        entityData.set(SURFACE_Y, tag.getDouble("SurfaceY").toFloat())
        owner = if (tag.hasUUID("Owner")) tag.getUUID("Owner") else null
        noPhysics = !landed
    }

    companion object {
        private const val MAX_HEALTH = 60f
        const val CALL_IN_TICKS = 200
        const val ARMING_TICKS = 100
        const val COUNTDOWN_TICKS = 200
        private val TICKET = TicketType.create("sbw_hellbomb_fuse", Comparator.naturalOrder<UUID>(), ARMING_TICKS + COUNTDOWN_TICKS + 40)
        const val DEPLOY_TICKS = 24
        const val CODE_LENGTH = 6
        // Enlarge around the mating face without lifting the bomb off the Hellpod elevator.
        internal const val MODEL_SCALE = 1.22f
        internal const val MODEL_FOOT_Y = .1844338
        internal const val WIDTH = 1.6f * MODEL_SCALE
        internal val HEIGHT = ((2.23 - MODEL_FOOT_Y) * MODEL_SCALE + MODEL_FOOT_Y).toFloat()
        const val SCREEN_WIDTH = .492
        const val SCREEN_HEIGHT = .289
        val SCREEN_CENTER = Vec3(0.0, 24.508 / 16.0, -.5455)
        private val LANDED = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val CODE = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.INT)
        private val PROGRESS = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.INT)
        private val FUSE_END = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.LONG)
        private val FUSE_START = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.LONG)
        private val LAUNCH = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.LONG)
        private val ARRIVAL = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.LONG)
        private val LANDED_AT = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.LONG)
        private val START_Y = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.FLOAT)
        private val SURFACE_Y = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.FLOAT)
        private val ERROR_UNTIL = SynchedEntityData.defineId(HellbombEntity::class.java, EntityDataSerializers.LONG)
    }
}

