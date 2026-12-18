package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.item.SiloDesignatorItem
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraftforge.network.NetworkHooks
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.server.level.TicketType
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

class SiloMissileEntity(type: EntityType<*>, level: Level) : Entity(type, level) {
    private var operator: UUID? = null
    var stormRound: Boolean
        get() = entityData.get(STORM_ROUND)
        private set(value) { entityData.set(STORM_ROUND, value) }

    // Fit the 0.355 m silo body inside the 0.179 m VLS opening.
    val missileScale get() = if (stormRound) .48f else 1f
    val guidingTankId get() = entityData.get(GUIDING_TANK)

    fun configureStorm(player: ServerPlayer, start: Vec3, target: Vec3, tankId: Int) {
        moveTo(start.x, start.y, start.z, 0f, -90f)
        climbRemaining = LAUNCH_CLIMB_BLOCKS
        operator = player.uuid
        stormRound = true
        entityData.set(GUIDING_TANK, tankId)
        guideStorm(tankId, target)
    }

    fun guideStorm(tankId: Int, target: Vec3) {
        if (!stormRound || guidingTankId == 0 || guidingTankId != tankId) return
        aim = target
        entityData.set(AIM, vectorTag(aim))
    }

    fun finishStormGuide() {
        entityData.set(GUIDING_TANK, 0)
    }

    private var guidance = false
    private var age = 0
    private var waitingForChunks = 0
    private val flightChunks = HashSet<ChunkPos>(3)
    private var climbRemaining = 0.0
    private var aim = Vec3.ZERO
    private var clientDestination = Vec3.ZERO
    private var clientSteps = 0
    private var previousFlightDirection = UP
    private var flightDirection = UP

    val designatorPlayerId get() = entityData.get(OPERATOR_ID)
    val designatorPoint get() = vector(entityData.get(AIM))
    fun renderDirection(partial: Float): Vec3 = previousFlightDirection.lerp(flightDirection, partial.toDouble()).normalize()

    init { isNoGravity = true }

    fun configure(player: ServerPlayer, start: Vec3) {
        moveTo(start.x, start.y, start.z, 0f, -90f)
        climbRemaining = LAUNCH_CLIMB_BLOCKS
        operator = player.uuid
        aim = aimPoint(player)
        guidance = true
        entityData.set(OPERATOR_ID, player.id)
        entityData.set(AIM, vectorTag(aim))
    }

    fun guidedBy(player: ServerPlayer) = guidance && operator == player.uuid && !isRemoved

    fun release(player: ServerPlayer, sampleFinalPoint: Boolean = false) {
        if (!guidedBy(player)) return
        if (sampleFinalPoint) updateTarget(player)
        lockTarget()
    }

    private fun updateTarget(player: ServerPlayer) {
        aim = aimPoint(player)
        entityData.set(AIM, vectorTag(aim))
    }

    private fun lockTarget() {
        if (!guidance) return
        val server = level() as? ServerLevel
        val player = operator?.let { server?.getPlayerByUUID(it) }
        guidance = false
        entityData.set(OPERATOR_ID, 0)
        if (server != null && player != null) {
            for (layer in listOf("a", "b")) {
                val sound = ModSounds.EVENTS.getValue("sfx_solo_silo_guide_end_$layer").get()
                server.playSound(null, player.x, player.eyeY - .25, player.z, sound, SoundSource.PLAYERS, 1f, 1f)
            }
        }
    }

    override fun tick() {
        super.tick()
        val server = level() as? ServerLevel
        if (server == null) {
            tickVisual()
            return
        }
        if (guidingTankId != 0 && ((server.getEntity(guidingTankId) as? BastionEntity)?.guiding(this) != true)) finishStormGuide()
        val flightAge = age + 1
        val player = operator?.let { server.getPlayerByUUID(it) } as? ServerPlayer
        if (guidance) {
            if (player != null && player.isAlive && !player.isSpectator &&
                player.containerMenu === player.inventoryMenu &&
                SiloDesignatorItem.missileId(player.mainHandItem) == uuid) {
                if (tickCount % 2 == 0) updateTarget(player)
            } else lockTarget()
        }

        val from = position()
        val lifetime = if (stormRound) STORM_FLIGHT_TICKS else MAX_FLIGHT_TICKS
        if (flightAge > lifetime) {
            // A lost target or a continuously moved beam cannot leave a missile flying forever.
            lockTarget()
            discard()
            return
        }
        val toward = aim.subtract(from)
        val distance = toward.length()
        val acceleration = if (stormRound) STORM_ACCELERATION else ACCELERATION
        val speed = (STARTING_SPEED + acceleration * age / TICKS_PER_SECOND)
            .coerceAtMost(PREFERRED_SPEED) / TICKS_PER_SECOND
        val leavingWell = climbRemaining > 1e-6
        val forward = if (leavingWell) UP else Vec3.directionFromRotation(xRot, yRot)
        val target = if (distance < 1e-6) forward else toward.scale(1.0 / distance)
        val angle = if (leavingWell) 0.0 else acos(forward.dot(target).coerceIn(-1.0, 1.0))
        val turn = if (stormRound) {
            val fraction = (angle / Math.toRadians(45.0)).coerceIn(0.0, 1.0)
            (6.0 + 4.0 * fraction) / TICKS_PER_SECOND
        } else TURN_PER_TICK
        val arriving = !leavingWell && angle <= turn && distance <= speed
        val direction = when {
            leavingWell -> forward
            angle <= turn -> target
            else -> {
                val tangent = target.subtract(forward.scale(cos(angle))).normalize().let {
                    if (it.lengthSqr() > .5) it
                    else if (abs(forward.y) > .9) forward.cross(Vec3(1.0, 0.0, 0.0)).normalize()
                    else forward.cross(Vec3(0.0, 1.0, 0.0)).normalize()
                }
                forward.scale(cos(turn)).add(tangent.scale(sin(turn))).normalize()
            }
        }
        // While turning, cap movement so the aim direction cannot change faster than the missile can turn.
        val step = when {
            leavingWell -> minOf(speed, climbRemaining)
            angle <= turn -> speed
            else -> minOf(speed, distance * .16)
        }
        val next = if (arriving) aim else from.add(direction.scale(step))
        keepFlightChunksTicking(server, from, next, next.add(direction.scale(CHUNK_LOOKAHEAD)))
        if (!server.isPositionEntityTicking(BlockPos.containing(next)) || loadedEnd(server, from, next) != next) {
            if (++waitingForChunks > MAX_CHUNK_WAIT_TICKS) discard()
            return
        }
        age = flightAge

        // Collision uses the whole travelled segment so a fast missile cannot skip a block.
        val block = server.clip(ClipContext(from, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
        val impact = if (block.type == HitResult.Type.BLOCK) block.location else next
        val entity = if (!leavingWell) ProjectileUtil.getEntityHitResult(server, this, from, impact,
            boundingBox.expandTowards(next.subtract(from)).inflate(.3)) {
            it.isAlive && it.isPickable && it.uuid != operator && it !is ItemDeliveryHellpodEntity && it !is SiloMissileEntity
        } else null
        if (entity != null || block.type == HitResult.Type.BLOCK || arriving) {
            lockTarget()
            SentryExplosion.soloSilo(server, this, player, entity?.location ?: impact)
            discard()
            return
        }

        if (leavingWell) climbRemaining -= step
        if (direction.lengthSqr() > 1e-8) {
            yRot = Math.toDegrees(atan2(-direction.x, direction.z)).toFloat()
            xRot = -Math.toDegrees(atan2(direction.y, sqrt(direction.x * direction.x + direction.z * direction.z))).toFloat()
            entityData.set(FLIGHT_ANGLES, encodeAngles(yRot, xRot))
        }
        setPos(next)
        // The original launch event starts its pass-by layer 2.7 seconds after ignition.
        if (flightAge == 54) SoloSiloAudio.play(server, next, "flyby")
    }

    private fun keepFlightChunksTicking(server: ServerLevel, from: Vec3, next: Vec3, ahead: Vec3) {
        val desired = setOf(ChunkPos(BlockPos.containing(from)), ChunkPos(BlockPos.containing(next)),
            ChunkPos(BlockPos.containing(ahead)))
        for (chunk in desired) {
            if (flightChunks.add(chunk)) server.chunkSource.addRegionTicket(FLIGHT_TICKET, chunk, 2, uuid, true)
        }
        val iterator = flightChunks.iterator()
        while (iterator.hasNext()) {
            val chunk = iterator.next()
            if (chunk in desired) continue
            server.chunkSource.removeRegionTicket(FLIGHT_TICKET, chunk, 2, uuid, true)
            iterator.remove()
        }
    }

    override fun remove(reason: RemovalReason) {
        val server = level() as? ServerLevel
        if (server != null) {
            for (chunk in flightChunks) server.chunkSource.removeRegionTicket(FLIGHT_TICKET, chunk, 2, uuid, true)
        }
        flightChunks.clear()
        super.remove(reason)
    }

    private fun tickVisual() {
        if (clientSteps > 0) {
            setPos(position().lerp(clientDestination, 1.0 / clientSteps))
            clientSteps--
        }
        previousFlightDirection = flightDirection
        val angles = entityData.get(FLIGHT_ANGLES)
        flightDirection = Vec3.directionFromRotation(angles.toShort() * .01f, (angles shr 16) * .01f)
        val exhaust = flightDirection.scale(-1.0)
        val tail = position().add(exhaust.scale((MODEL_ORIGIN_Y + .10) * missileScale))
        level().addParticle(ParticleTypes.FLAME, tail.x, tail.y, tail.z,
            exhaust.x * .24, exhaust.y * .24, exhaust.z * .24)
        if (tickCount % 2 == 0) level().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
            tail.x, tail.y, tail.z, exhaust.x * .045, .012 + exhaust.y * .045, exhaust.z * .045)
    }

    override fun lerpTo(x: Double, y: Double, z: Double, yaw: Float, pitch: Float, steps: Int, teleport: Boolean) {
        clientDestination = Vec3(x, y, z)
        clientSteps = 2
    }

    override fun shouldRenderAtSqrDistance(distance: Double) = distance < TARGET_RANGE * TARGET_RANGE

    override fun getAddEntityPacket(): Packet<ClientGamePacketListener> = NetworkHooks.getEntitySpawningPacket(this)

    override fun defineSynchedData() {
        entityData.define(STORM_ROUND, false)
        entityData.define(GUIDING_TANK, 0)
        entityData.define(OPERATOR_ID, 0)
        entityData.define(AIM, CompoundTag())
        entityData.define(FLIGHT_ANGLES, encodeAngles(0f, -90f))
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        operator?.let { tag.putUUID("Operator", it) }
        tag.putBoolean("StormRound",stormRound)
        tag.put("Aim", vectorTag(aim))
        tag.putInt("FlightAge", age)
        tag.putDouble("ClimbRemaining", climbRemaining)
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        operator = if (tag.hasUUID("Operator")) tag.getUUID("Operator") else null
        stormRound = tag.getBoolean("StormRound")
        aim = vector(tag.getCompound("Aim"))
        age = tag.getInt("FlightAge")
        climbRemaining = tag.getDouble("ClimbRemaining").coerceIn(0.0, LAUNCH_CLIMB_BLOCKS)
        entityData.set(FLIGHT_ANGLES, encodeAngles(yRot, xRot))
        // A server restart ends the held trigger, but preserves the committed target.
        lockTarget()
    }

    companion object {
        const val TARGET_RANGE = 750.0
        private const val STARTING_SPEED = 1.0
        private const val PREFERRED_SPEED = 200.0
        private const val ACCELERATION = 50.0
        private const val TICKS_PER_SECOND = 20.0
        // Provisional: the unpacked deployment animation does not include free-flight height.
        private const val LAUNCH_CLIMB_BLOCKS = 32.0
        private const val TURN_PER_TICK = .30
        const val MODEL_ORIGIN_Y = 28.35 / 16.0
        // SeekingMissileComponentData 15150485993766777854, separate from the portable silo.
        private const val STORM_ACCELERATION = 200.0
        private const val STORM_FLIGHT_TICKS = 8 * 20
        private const val MAX_FLIGHT_TICKS = 210
        private const val MAX_CHUNK_WAIT_TICKS = 200
        private const val CHUNK_LOOKAHEAD = 32.0
        private val FLIGHT_TICKET = TicketType.create("helldivers_silo_missile", Comparator.naturalOrder<UUID>(), 420)
        private val UP = Vec3(0.0, 1.0, 0.0)
        private val FLIGHT_ANGLES = SynchedEntityData.defineId(SiloMissileEntity::class.java, EntityDataSerializers.INT)
        private val STORM_ROUND = SynchedEntityData.defineId(SiloMissileEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val GUIDING_TANK = SynchedEntityData.defineId(SiloMissileEntity::class.java, EntityDataSerializers.INT)
        private val OPERATOR_ID = SynchedEntityData.defineId(SiloMissileEntity::class.java, EntityDataSerializers.INT)
        private val AIM = SynchedEntityData.defineId(SiloMissileEntity::class.java, EntityDataSerializers.COMPOUND_TAG)

        // Each signed half of the tracked integer stores one angle in hundredths of a degree.
        private fun encodeAngles(yaw: Float, pitch: Float): Int =
            (Math.round(yaw * 100f) shl 16) or (Math.round(pitch * 100f) and 0xffff)

        private fun vectorTag(value: Vec3) = CompoundTag().also {
            it.putDouble("X", value.x)
            it.putDouble("Y", value.y)
            it.putDouble("Z", value.z)
        }

        private fun vector(tag: CompoundTag) = Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"))

        // Walk chunk boundaries before the block raycast, so diagonal rays also stay in loaded terrain.
        private fun loadedEnd(level: ServerLevel, from: Vec3, to: Vec3): Vec3 {
            val travel = to.subtract(from)
            var chunkX = floor(from.x / 16.0).toInt()
            var chunkZ = floor(from.z / 16.0).toInt()
            val stepX = if (travel.x > 0) 1 else -1
            val stepZ = if (travel.z > 0) 1 else -1
            val strideX = 16.0 / abs(travel.x)
            val strideZ = 16.0 / abs(travel.z)
            var crossX = if (travel.x == 0.0) Double.POSITIVE_INFINITY
                else ((chunkX + if (stepX > 0) 1 else 0) * 16.0 - from.x) / travel.x
            var crossZ = if (travel.z == 0.0) Double.POSITIVE_INFINITY
                else ((chunkZ + if (stepZ > 0) 1 else 0) * 16.0 - from.z) / travel.z
            var progress = 0.0
            while (progress <= 1.0) {
                if (!level.hasChunk(chunkX, chunkZ)) {
                    val inset = .025 / travel.length().coerceAtLeast(.025)
                    return from.lerp(to, (progress - inset).coerceAtLeast(0.0))
                }
                if (crossX < crossZ) {
                    chunkX += stepX
                    progress = crossX
                    crossX += strideX
                } else {
                    chunkZ += stepZ
                    progress = crossZ
                    crossZ += strideZ
                }
            }
            return to
        }

        fun aimPoint(player: ServerPlayer, eye: Vec3 = player.eyePosition,
                     ray: Vec3 = player.lookAngle, vehicle: Entity? = null): Vec3 {
            val level = player.serverLevel()
            val end = loadedEnd(level, eye, eye.add(ray.scale(TARGET_RANGE)))
            val block = level.clip(ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
            val stop = block.location
            val entity = ProjectileUtil.getEntityHitResult(level, player, eye, stop,
                if (vehicle == null) player.boundingBox.expandTowards(stop.subtract(eye)).inflate(.5)
                else net.minecraft.world.phys.AABB(eye, stop).inflate(1.0)) {
                it.isAlive && it.isPickable && it !is SiloMissileEntity && (vehicle == null || it.rootVehicle !== vehicle)
            }
            if (entity != null) return entity.location
            if (block.type == HitResult.Type.BLOCK) return stop
            // Aiming above the horizon keeps the missile's final destination on loaded terrain.
            val column = BlockPos.containing(stop)
            val ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, column.x, column.z)
            return Vec3(stop.x, ground.toDouble(), stop.z)
        }
    }
}

