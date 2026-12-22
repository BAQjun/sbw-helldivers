package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.stratagem.Stratagems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.Vec2
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

class PelicanDeliveryEntity(type: EntityType<*>, level: Level) : Entity(type, level) {
    private var site = Vec3.ZERO
    private var startAt = 0L
    private var lastFlightTick = -1L
    private var ingressDistance = 0.0
    private var resolved = false
    private var departureAt = -1L
    private var landed = false
    private var interpolationTarget = Vec3.ZERO
    private var interpolationTicks = 0
    private var lastNetworkTick = -1

    init {
        // Also applies to client replicas, which never execute prepare().
        noCulling = true
    }
    private val flightChunks = mutableSetOf<ChunkPos>()
    private val cannon = PelicanCannon(this)
    private var previousCannonAngles = Vec2.ZERO
    private var currentCannonAngles = Vec2.ZERO
    internal var deployer: UUID? = null
        private set

    val delivered get() = resolved && landed
    val aborted get() = resolved && !landed
    val supplyCargo get() = entityData.get(SUPPLY)
    val flamerCargo get() = entityData.get(FLAMER)
    val bastionCargo get() = entityData.get(BASTION)
    val stormCargo get() = entityData.get(STORM)
    val patriotCargo get() = entityData.get(PATRIOT)
    val emancipatorCargo get() = entityData.get(EMANCIPATOR)
    val cargoDrop get() = if (patriotCargo) 4.05 else if (bastionCargo) 3.42 else CARGO_DROP
    val hasCargo get() = !entityData.get(RELEASED)
    val departureStart get() = entityData.get(DEPARTURE_START)
    val flightStart get() = entityData.get(FLIGHT_START)
    val departing get() = departureStart >= 0L
    val hoverStart get() = flightStart + APPROACH_TICKS
    val hovering get() = !departing && level().gameTime >= hoverStart

    fun cannonAngles(partial: Float): Vec2 = Vec2(
        Mth.lerp(partial, previousCannonAngles.x, currentCannonAngles.x),
        Mth.lerp(partial, previousCannonAngles.y, currentCannonAngles.y),
    )

    internal fun setCannonAngles(yaw: Float, pitch: Float) {
        entityData.set(CANNON_YAW, yaw)
        entityData.set(CANNON_PITCH, pitch)
    }

    fun clampTime(partialTick: Float): Float {
        val started = entityData.get(CLAMP_START)
        if (started < 0L) return 0f
        val closing = entityData.get(CLAMP_CLOSE)
        val now = level().gameTime + partialTick.toDouble()
        val age = if (closing < 0L) now - started
            else (closing - started).coerceAtMost(CLAMP_TICKS.toLong()) - (now - closing)
        return (age.toFloat() / 20f).coerceIn(0f, CLAMP_TICKS / 20f)
    }

    fun engineTilt(partial: Float): Float {
        val now = level().gameTime + partial.toDouble()
        val vector = if (departing) {
            -CRUISE_TILT * progress(now - departureStart, 0.0, 37.0)
        } else {
            val fraction = (now - flightStart) / APPROACH_TICKS
            val braking = progress(fraction, .26, .66)
            val settling = progress(fraction, .66, 1.0)
            -CRUISE_TILT * (1.0 - braking) + BRAKE_TILT * braking * (1.0 - settling)
        }
        // The bank of the nacelles is relative to the aircraft's animated pitch.
        return vector.toFloat() + flightPitch(partial)
    }

    fun flightPitch(partial: Float): Float {
        val now = level().gameTime + partial.toDouble()
        val exit = departureStart
        if (exit >= 0) {
            val fraction = ((now - exit) / DEPARTURE_TICKS).coerceIn(0.0, 1.0)
            val blend = 1.0 - progress(now - exit, 0.0, HOVER_EXIT_TICKS)
            return (sin(fraction * Math.PI) * 9 + hoverPitch(exit - hoverStart.toDouble()) * blend).toFloat()
        }
        val age = (now - flightStart).coerceAtLeast(0.0)
        val fraction = (age / APPROACH_TICKS).coerceIn(0.0, 1.0)
        val brake = ((fraction - BRAKE_START) / (1.0 - BRAKE_START)).coerceIn(0.0, 1.0)
        return (7.0 * (1.0 - progress(fraction, .10, .43)) -
            8.0 * sin(brake * Math.PI) + hoverPitch(age - APPROACH_TICKS)).toFloat()
    }

    fun flightRoll(partial: Float): Float {
        val now = level().gameTime + partial.toDouble()
        val sample = if (departing) departureStart.toDouble() else now
        val blend = if (departing) 1.0 - progress(now - sample, 0.0, HOVER_EXIT_TICKS) else 1.0
        val elapsed = sample - hoverStart
        return (blend * progress(elapsed, 0.0, 22.0) *
            (2.35 * sin(elapsed * .078 + hoverPhase) + .65 * sin(elapsed * .135))).toFloat()
    }

    private val hoverPhase get() = (uuid.leastSignificantBits and 255L) * (Math.PI * 2.0 / 256.0)

    private fun hoverPitch(elapsed: Double) =
        progress(elapsed, 0.0, 22.0) * (1.8 * sin(elapsed * .064 + hoverPhase + .8) + .60 * sin(elapsed * .135))

    private fun hoverDisplacement(elapsed: Double): Vec3 {
        val growth = progress(elapsed, 0.0, 30.0)
        val x = .48 * sin(elapsed * .070 + hoverPhase) + .12 * sin(elapsed * .131)
        val y = .39 * sin(elapsed * .079 + .9) + .13 * sin(elapsed * .119 + hoverPhase)
        val z = .31 * sin(elapsed * .062 + hoverPhase + 1.7)
        return Vec3(x, y, z).scale(growth).yRot(-yRot * Mth.DEG_TO_RAD)
    }

    private fun cargoPosition(): Vec3 =
        position().add(Vec3(0.0, -cargoDrop, 0.0)
            .zRot(-flightRoll(0f) * Mth.DEG_TO_RAD)
            .xRot(-flightPitch(0f) * Mth.DEG_TO_RAD)
            .yRot(-yRot * Mth.DEG_TO_RAD))

    override fun defineSynchedData() {
        entityData.define(RELEASED, false)
        entityData.define(SUPPLY, false)
        entityData.define(FLAMER, false)
        entityData.define(BASTION, false)
        entityData.define(STORM, false)
        entityData.define(PATRIOT, false)
        entityData.define(EMANCIPATOR, false)
        entityData.define(FLIGHT_START, 0L)
        entityData.define(DEPARTURE_START, -1L)
        entityData.define(CLAMP_START, -1L)
        entityData.define(CLAMP_CLOSE, -1L)
        entityData.define(CANNON_YAW, 0f)
        entityData.define(CANNON_PITCH, 0f)
    }

    private fun configure(ground: Vec3, heading: Float, distance: Double) {
        site = ground
        startAt = level().gameTime
        lastFlightTick = startAt
        ingressDistance = distance
        entityData.set(FLIGHT_START, startAt)
        isNoGravity = true
        noPhysics = true
        val start = approachPosition(site, heading, ingressDistance, 0.0)
        moveTo(start.x, start.y, start.z, heading, 0f)
    }

    override fun tick() {
        super.tick()
        val world = level() as? ServerLevel
        if (world == null) {
            previousCannonAngles = currentCannonAngles
            currentCannonAngles = Vec2(entityData.get(CANNON_YAW), entityData.get(CANNON_PITCH))
            if (interpolationTicks > 0) {
                val next = position().lerp(interpolationTarget, 1.0 / interpolationTicks--)
                setPos(next.x, next.y, next.z)
            }
            return
        }
        if (!Stratagems.dimensionAllowed(world.dimension().location().toString())) {
            discard()
            return
        }
        val now = world.gameTime
        // The distant entry chunk can take several ticks to start ticking this entity.
        if (lastFlightTick >= 0L && now > lastFlightTick + 1) postponeFlight(now - lastFlightTick - 1)
        lastFlightTick = now
        val age = now - startAt
        val next = routePosition(now)
        updateFlightChunks(world, now, next)
        if (!world.hasChunkAt(BlockPos.containing(next))) {
            postponeFlight(1)
            return
        }
        val displacement = next.subtract(position())
        setPos(next.x, next.y, next.z)
        cannon.tick(world, now, displacement)
        // A distant approach can be audible before the listener tracks the aircraft entity.
        if (age == FAR_APPROACH_CUE_TICKS) playCue("pelican_far_approach", .794f)
        if (age == HOVER_MECHANISM_CUE_TICKS) playCue("pelican_hover_mechanism", .251f)

        if (resolved) {
            if (now >= departureAt && !departing) {
                entityData.set(DEPARTURE_START, departureAt)
            }
            if (now - departureAt >= DEPARTURE_TICKS) discard()
            return
        }
        if (age < APPROACH_TICKS + MIN_HOVER_TICKS) return

        val clampStart = entityData.get(CLAMP_START)
        val timedOut = age >= FLIGHT_TO_DROP_TICKS + LANDING_WAIT_TICKS
        val cargo = cargoPosition()
        if (clampStart < 0 && !timedOut) {
            val aligned = cargo.subtract(site).horizontalDistanceSqr() <= RELEASE_ALIGNMENT * RELEASE_ALIGNMENT
            if (aligned && fitsCargo(world, site, cargo, this)) {
                entityData.set(CLAMP_START, now)
                playCue("pelican_clamp_release", .355f)
            }
            return
        }
        val releaseReady = clampStart >= 0 && now - clampStart >= CARGO_RELEASE_TICKS
        landed = releaseReady && fitsCargo(world, site, cargo, this) && dropVehicle(world, cargo)
        if (!landed && !timedOut) return
        resolved = true
        entityData.set(RELEASED, landed)
        if (!landed) entityData.set(CLAMP_CLOSE, now)
        // Keep the skids clear of the vehicle until it has landed and the clamps finish opening.
        departureAt = maxOf(now + POST_DROP_HOVER_TICKS, clampStart + CLAMP_TICKS)
    }

    private fun postponeFlight(ticks: Long) {
        if (resolved) {
            departureAt += ticks
            if (departing) entityData.set(DEPARTURE_START, departureAt)
        }
        startAt += ticks
        entityData.set(FLIGHT_START, startAt)
        for (clock in listOf(CLAMP_START, CLAMP_CLOSE)) {
            val recorded = entityData.get(clock)
            if (recorded >= 0L) entityData.set(clock, recorded + ticks)
        }
    }

    private fun routePosition(now: Long): Vec3 {
        val exit = departureAt
        if (exit >= 0L && now >= exit) {
            val fraction = ((now - exit).toDouble() / DEPARTURE_TICKS).coerceIn(0.0, 1.0)
            val overlap = 1.0 - progress((now - exit).toDouble(), 0.0, HOVER_EXIT_TICKS)
            return departurePosition(site, yRot, ingressDistance, fraction)
                .add(hoverDisplacement((exit - startAt - APPROACH_TICKS).toDouble()).scale(overlap))
        }
        val elapsed = (now - startAt).toDouble()
        return approachPosition(site, yRot, ingressDistance, (elapsed / APPROACH_TICKS).coerceIn(0.0, 1.0))
            .add(hoverDisplacement(elapsed - APPROACH_TICKS))
    }

    fun keepRouteLoaded(world: ServerLevel) {
        val now = world.gameTime
        updateFlightChunks(world, now, routePosition(now))
    }

    private fun updateFlightChunks(world: ServerLevel, now: Long, next: Vec3) {
        val required = mutableSetOf(chunkPosition(), ChunkPos(BlockPos.containing(next)))
        for (lead in 5L..30L step 5) {
            required.add(ChunkPos(BlockPos.containing(routePosition(now + lead))))
        }
        for (chunk in required) {
            if (flightChunks.add(chunk)) world.chunkSource.addRegionTicket(FLIGHT_TICKET, chunk, 2, uuid, true)
        }
        for (chunk in flightChunks - required) {
            world.chunkSource.removeRegionTicket(FLIGHT_TICKET, chunk, 2, uuid, true)
            flightChunks.remove(chunk)
        }
    }

    override fun remove(reason: RemovalReason) {
        (level() as? ServerLevel)?.let { world ->
            for (chunk in flightChunks) world.chunkSource.removeRegionTicket(FLIGHT_TICKET, chunk, 2, uuid, true)
            flightChunks.clear()
        }
        super.remove(reason)
    }

    override fun lerpTo(x: Double, y: Double, z: Double, yaw: Float, pitch: Float, steps: Int, teleport: Boolean) {
        interpolationTarget = Vec3(x, y, z)
        // A client outside the ticking range can still receive movement packets.
        // Never leave the aircraft stuck at its ingress position waiting for a tick.
        if (tickCount == lastNetworkTick || position().distanceToSqr(interpolationTarget) > 32.0 * 32.0) {
            setPos(x, y, z)
            xo = x; yo = y; zo = z
            xOld = x; yOld = y; zOld = z
            interpolationTicks = 0
        } else {
            interpolationTicks = 2
        }
        lastNetworkTick = tickCount
        yRot = yaw
    }

    override fun getAddEntityPacket() = net.minecraftforge.network.NetworkHooks.getEntitySpawningPacket(this)

    override fun getBoundingBoxForCulling(): AABB =
        super.getBoundingBoxForCulling().inflate(4.0, 5.0, 4.0).expandTowards(xo - x, yo - y, zo - z)

    override fun shouldRenderAtSqrDistance(distance: Double) = distance < 320.0 * 320.0

    private fun dropVehicle(world: ServerLevel, release: Vec3): Boolean {
        val frv = (if (emancipatorCargo) ModEntities.EMANCIPATOR.get() else if (patriotCargo) ModEntities.PATRIOT.get() else if (stormCargo) ModEntities.STORM.get() else if (bastionCargo) ModEntities.BASTION.get() else if (flamerCargo) ModEntities.FRV_FLAMER.get() else if (supplyCargo) ModEntities.FRV_SUPPLY.get() else ModEntities.FRV.get()).create(world) ?: return false
        frv.moveTo(release.x, release.y, release.z, yRot, 0f)
        frv.health = frv.getMaxHealth()
        if (frv is FrvEntity && supplyCargo) frv.beginRoofDeployment()
        if (!world.addFreshEntity(frv)) return false
        playCue("pelican_cargo_drop", .562f)
        return true
    }

    private fun playCue(key: String, volume: Float) {
        ModSounds.EVENTS[key]?.let {
            level().playSound(null, x, y, z, it.get(), SoundSource.NEUTRAL, volume, 1f)
        }
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        site = Vec3(tag.getDouble("SiteX"), tag.getDouble("SiteY"), tag.getDouble("SiteZ"))
        startAt = tag.getLong("Start")
        if (tag.contains("LastFlightTick")) lastFlightTick = tag.getLong("LastFlightTick")
        entityData.set(SUPPLY, tag.getBoolean("SupplyCargo"))
        entityData.set(FLAMER, tag.getBoolean("FlamerCargo"))
        entityData.set(BASTION, tag.getBoolean("BastionCargo"))
        entityData.set(STORM, tag.getBoolean("StormCargo"))
        entityData.set(PATRIOT, tag.getBoolean("PatriotCargo"))
        entityData.set(EMANCIPATOR, tag.getBoolean("EmancipatorCargo"))
        if (tag.hasUUID("Deployer")) deployer = tag.getUUID("Deployer")
        ingressDistance = tag.getDouble("IngressDistance")
        resolved = tag.getBoolean("Resolved")
        landed = tag.getBoolean("Delivered")
        departureAt = if (resolved) tag.getLong("Departure") else -1L
        entityData.set(FLIGHT_START, startAt)
        entityData.set(RELEASED, landed)
        if (departureAt >= 0L && tag.getBoolean("DeparturePlayed")) entityData.set(DEPARTURE_START, departureAt)
        entityData.set(CLAMP_START, if (tag.contains("ClampStart")) tag.getLong("ClampStart") else -1L)
        if (resolved && !landed) entityData.set(CLAMP_CLOSE, if (tag.contains("ClampClose")) tag.getLong("ClampClose") else departureAt)
        isNoGravity = true
        noPhysics = true
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        tag.putDouble("SiteX", site.x)
        tag.putDouble("SiteY", site.y)
        tag.putDouble("SiteZ", site.z)
        tag.putLong("Start", startAt)
        tag.putLong("LastFlightTick", lastFlightTick)
        tag.putBoolean("SupplyCargo", supplyCargo)
        tag.putBoolean("FlamerCargo", flamerCargo)
        tag.putBoolean("BastionCargo", bastionCargo)
        tag.putBoolean("StormCargo", stormCargo)
        tag.putBoolean("PatriotCargo", patriotCargo)
        tag.putBoolean("EmancipatorCargo", emancipatorCargo)
        deployer?.let { tag.putUUID("Deployer", it) }
        tag.putDouble("IngressDistance", ingressDistance)
        tag.putBoolean("Resolved", resolved)
        tag.putBoolean("Delivered", landed)
        tag.putLong("Departure", departureAt)
        tag.putBoolean("DeparturePlayed", departing)
        tag.putLong("ClampStart", entityData.get(CLAMP_START))
        tag.putLong("ClampClose", entityData.get(CLAMP_CLOSE))
    }

    companion object {
        const val STRATAGEM_ID = "fast_recon_vehicle"
        fun isVehicle(id: String) = id == STRATAGEM_ID || id == "frv_supply" || id == "frv_flamer" || id == "bastion" || id == "storm" || id == "patriot" || id == "emancipator"
        private const val APPROACH_TICKS = 134
        private const val MIN_HOVER_TICKS = 54
        private const val CLAMP_TICKS = 60 // The extracted frv_releases clip is three seconds long.
        private const val CARGO_RELEASE_TICKS = 40 // Release cue follows the clamp cue by about two seconds.
        const val FLIGHT_TO_DROP_TICKS = 234 // Beacon ETA; alignment and clearance govern actual release.
        private const val RELEASE_ALIGNMENT = .44
        private const val HOVER_EXIT_TICKS = 32.0
        const val CALL_TICKS = 291
        private const val FAR_APPROACH_CUE_TICKS = 18L
        const val APPROACH_CUE_TICKS = 63
        private const val HOVER_MECHANISM_CUE_TICKS = 159L
        const val LANDING_WAIT_TICKS = 80
        private const val POST_DROP_HOVER_TICKS = 24
        private const val DEPARTURE_TICKS = 93
        private const val APPROACH_HEIGHT = 76.0
        private const val DEPARTURE_HEIGHT = 60.0
        private const val HOVER_HEIGHT = 8.5
        private const val BRAKE_START = .26
        private const val CRUISE_TILT = 65.0
        private const val BRAKE_TILT = 14.0
        private const val INGRESS_DISTANCE = 234.0
        private const val EGRESS_DISTANCE = 240.0
        private const val LOCAL_CLEARANCE_DISTANCE = 40.0
        const val CARGO_DROP = 2.25
        private val FLIGHT_TICKET = TicketType.create("helldivers_pelican_delivery", Comparator.naturalOrder<UUID>(), 720)
        private val RELEASED = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val SUPPLY = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val FLAMER = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val BASTION = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val STORM = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val PATRIOT = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val EMANCIPATOR = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val FLIGHT_START = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.LONG)
        private val DEPARTURE_START = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.LONG)
        private val CLAMP_START = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.LONG)
        private val CLAMP_CLOSE = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.LONG)
        private val CANNON_YAW = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.FLOAT)
        private val CANNON_PITCH = SynchedEntityData.defineId(PelicanDeliveryEntity::class.java, EntityDataSerializers.FLOAT)

        fun prepare(world: ServerLevel, beacon: Vec3, heading: Float, deployer: UUID?, supply: Boolean = false, flamer: Boolean = false, bastion: Boolean = false, storm: Boolean = false, patriot: Boolean = false, emancipator: Boolean = false): PelicanDeliveryEntity? {
            val center = BlockPos.containing(beacon)
            val offsets = (-16..16 step 2).flatMap { dx -> (-16..16 step 2).map { dz -> dx to dz } }
                .filter { (dx, dz) -> dx * dx + dz * dz <= 16 * 16 }
                .sortedBy { (dx, dz) -> dx * dx + dz * dz }
            val terrain = mutableMapOf<Long, Int>()
            for ((dx, dz) in offsets) {
                val pos = center.offset(dx, 0, dz)
                if (!world.hasChunkAt(pos)) continue
                val top = world.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.x, pos.z)
                if (abs(top - beacon.y) > 8 || top + ceil(APPROACH_HEIGHT).toInt() >= world.maxBuildHeight) continue
                val ground = Vec3(pos.x + .5, top.toDouble(), pos.z + .5)
                if (!fitsCargo(world, ground, large = bastion || storm, walker = patriot || emancipator)) continue
                for (distance in listOf(INGRESS_DISTANCE, 176.0, 128.0, 96.0, 64.0, 32.0)) {
                    for (bearing in listOf(heading, heading + 90f, heading - 90f, heading + 180f)) {
                        if (!routeClear(world, ground, bearing, distance, true, terrain) ||
                            !routeClear(world, ground, bearing, distance, false, terrain)) continue
                        return ModEntities.PELICAN_DELIVERY.get().create(world)?.apply {
                            this.deployer = deployer
                            entityData.set(SUPPLY, supply)
                            entityData.set(FLAMER, flamer)
                            entityData.set(BASTION, bastion || storm)
                            entityData.set(STORM, storm)
                            entityData.set(PATRIOT, patriot || emancipator)
                            entityData.set(EMANCIPATOR, emancipator)
                            configure(ground, bearing, distance)
                        }
                    }
                }
            }
            return null
        }

        private fun approachPosition(ground: Vec3, heading: Float, distance: Double, fraction: Double): Vec3 {
            val behind = Vec3.directionFromRotation(0f, heading).scale(-distance * (1.0 - approachTravel(fraction)))
            val height = HOVER_HEIGHT + (APPROACH_HEIGHT - HOVER_HEIGHT) * (1.0 - progress(fraction, .22, 1.0))
            return ground.add(behind.x, height, behind.z)
        }

        // Integral of cruising speed and the smooth deceleration to a hover.
        private fun approachTravel(fraction: Double): Double {
            val braking = ((fraction - BRAKE_START) / (1.0 - BRAKE_START)).coerceIn(0.0, 1.0)
            val brakingTravel = braking - braking * braking * braking * (1.0 - .5 * braking)
            return (minOf(fraction, BRAKE_START) + (1.0 - BRAKE_START) * brakingTravel) /
                (BRAKE_START + (1.0 - BRAKE_START) * .5)
        }

        private fun departurePosition(ground: Vec3, heading: Float, distance: Double, fraction: Double): Vec3 {
            val travel = distance * (EGRESS_DISTANCE / INGRESS_DISTANCE) * (1.0 - approachTravel(1.0 - fraction))
            val height = HOVER_HEIGHT + (DEPARTURE_HEIGHT - HOVER_HEIGHT) * progress(fraction, 0.0, .78)
            val forward = Vec3.directionFromRotation(0f, heading).scale(travel)
            return ground.add(forward.x, height, forward.z)
        }

        private fun routeClear(
            world: ServerLevel, ground: Vec3, heading: Float, distance: Double, carrying: Boolean,
            terrain: MutableMap<Long, Int>
        ): Boolean {
            val steps = ceil(distance).toInt()
            for (step in 0..steps) {
                val fraction = step.toDouble() / steps
                val point = if (carrying) approachPosition(ground, heading, distance, fraction)
                    else departurePosition(ground, heading, distance, fraction)
                val center = BlockPos.containing(point)
                val distanceToSite = point.subtract(ground).horizontalDistanceSqr()
                val nearSite = distanceToSite <= LOCAL_CLEARANCE_DISTANCE * LOCAL_CLEARANCE_DISTANCE
                val offsets = if (distanceToSite <= 12.0 * 12.0) -6..6 else -4..4 step 2
                val clearanceY = point.y - if (carrying) CARGO_DROP else 0.0
                for (dx in offsets) for (dz in offsets) {
                    val sample = center.offset(dx, -center.y, dz)
                    val height = terrain.getOrPut(sample.asLong()) {
                        when {
                            !world.worldBorder.isWithinBounds(sample) -> Int.MAX_VALUE
                            !world.hasChunkAt(sample) -> Int.MIN_VALUE
                            else -> world.getHeight(Heightmap.Types.MOTION_BLOCKING, sample.x, sample.z)
                        }
                    }
                    if (height > clearanceY || nearSite && height == Int.MIN_VALUE) return false
                }
            }
            return true
        }

        private fun fitsCargo(
            world: ServerLevel, ground: Vec3, cargo: Vec3 = ground.add(0.0, HOVER_HEIGHT - CARGO_DROP, 0.0),
            aircraft: Entity? = null, large: Boolean = (aircraft as? PelicanDeliveryEntity)?.bastionCargo == true,
            walker: Boolean = (aircraft as? PelicanDeliveryEntity)?.patriotCargo == true
        ): Boolean {
            val center = BlockPos.containing(cargo.x, ground.y, cargo.z)
            for (dx in -2..2) for (dz in -2..2) {
                val pos = center.offset(dx, 0, dz)
                if (!world.hasChunkAt(pos) || !world.worldBorder.isWithinBounds(pos)) return false
                val height = world.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.x, pos.z)
                if (height !in center.y - 1..center.y) return false
                val floor = pos.atY(height - 1)
                val state = world.getBlockState(floor)
                if (!state.fluidState.isEmpty || !state.isFaceSturdy(world, floor, Direction.UP)) return false
            }
            val radius = if (large) 4.8 else 2.55
            val release = AABB(cargo.x - radius, ground.y + .01, cargo.z - radius,
                cargo.x + radius, cargo.y + (if (walker) 4.05 else if (large) 3.25 else ModEntities.FRV.get().height.toDouble()), cargo.z + radius)
            return !world.getBlockCollisions(aircraft, release).iterator().hasNext() &&
                world.getEntities(aircraft, release) { it.isPickable && !it.isSpectator }.isEmpty()
        }

        private fun progress(value: Double, start: Double, end: Double): Double {
            val t = ((value - start) / (end - start)).coerceIn(0.0, 1.0)
            return t * t * t * (10 + t * (-15 + 6 * t))
        }
    }
}

