package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.config.server.VehicleConfig
import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.compat.TaczShieldAim
import net.minecraftforge.fml.ModList
import com.atsuishio.superbwarfare.data.gun.GunProp
import com.atsuishio.superbwarfare.data.gun.ShootParameters
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.atsuishio.superbwarfare.init.ModDamageTypes
import com.atsuishio.superbwarfare.init.ModSounds as SbwSounds
import com.atsuishio.superbwarfare.network.message.receive.ClientIndicatorMessage
import com.atsuishio.superbwarfare.data.vehicle.subdata.OBBInfo
import com.atsuishio.superbwarfare.tools.OBB
import com.atsuishio.superbwarfare.tools.sendPacket
import com.example.sbwhelldiver.asset.FrvGunReload
import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModSounds
import com.example.sbwhelldiver.init.ModParticles
import net.minecraft.core.Holder
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.sounds.SoundSource
import net.minecraft.sounds.SoundEvents
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec2
import org.joml.Matrix4d
import org.joml.Vector3d
import java.util.UUID
import java.util.function.Function
import net.minecraft.world.item.ItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.vehicle.DismountHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.util.Mth
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor

class FrvEntity(type: EntityType<*>, level: Level) : VehicleEntity(type, level) {
    private class Spring {
        var previous = 0f
        var position = 0f
        private var speed = 0f

        fun update(target: Float, travel: Float) {
            previous = position
            speed = (speed + (target - position) * .32f) * .66f
            position = (position + speed).coerceIn(-travel, travel)
        }

        fun reset(target: Float) {
            previous = target
            position = target
            speed = 0f
        }

        fun sample(partial: Float) = Mth.lerp(partial, previous, position)
    }

    private val previousWindowLean = FloatArray(GUNNER_SEAT)
    private val windowLean = FloatArray(GUNNER_SEAT)
    private val windowReturn = FloatArray(GUNNER_SEAT)
    private val windowRider = IntArray(GUNNER_SEAT) { -1 }
    private val windowAimRider = arrayOfNulls<Player>(GUNNER_SEAT)

    private val wheelTravel = Array(Wheel.entries.size) { Spring() }
    private val tireDrop = Array(Wheel.entries.size) { Spring() }
    private var struckWheel: Wheel? = null
    private var incomingVelocity = Vec3.ZERO
    private val bodyTravel = Spring()
    private var previousSteering = 0f
    private var steering = 0f
    private var lastWheelPosition: Vec3? = null
    private var lastWheelYaw = 0f
    private val previousWheelAngle = FloatArray(Wheel.entries.size)
    private val wheelAngle = FloatArray(Wheel.entries.size)
    private var wasGrounded = false
    private var lastVerticalSpeed = 0.0

    private var gunnerRequest: Player? = null
    private var lastGunInput = -100L
    private var requestedAim = Vec2.ZERO
    private val mountedGunData by lazy { GunData.from(ItemStack(ModItems.FRV_MOUNTED_HMG.get())) }
    private var fireRequester: Player? = null
    private var lastFireRequest = -100L
    private var wantsOptic = false
    private var previousGunAngles = Vec2.ZERO
    private var currentGunAngles = Vec2.ZERO
    private var previousGunRecoil = Vec2.ZERO
    private var currentGunRecoil = Vec2.ZERO
    private var nextShot = 0.0
    private var freeGunReload = false

    val gunAmmo get() = entityData.get(GUN_AMMO)
    val gunReserve get() = entityData.get(GUN_RESERVE)
    val gunRateLevel get() = entityData.get(GUN_RATE) + 1
    private val gunRate get() = FIRE_RATES[gunRateLevel - 1]
    val gunReloading get() = entityData.get(RELOAD_AT) >= 0L
    val lightsOn get() = !isWreck && entityData.get(LIGHTS_ON)

    fun chassisRotation(partial: Float): Quaternionf = Quaternionf()
        .rotationY(-getYaw(partial) * Mth.DEG_TO_RAD)
        .rotateX(getPitch(partial) * Mth.DEG_TO_RAD)
        .rotateZ(getRoll(partial) * Mth.DEG_TO_RAD)

    fun tireHealth(wheel: Wheel): Float = entityData.get(TIRE_HEALTH[wheel.ordinal])

    fun tireIsFlat(wheel: Wheel) = tireHealth(wheel) <= 0f
    private fun tireDrop(wheel: Wheel, partial: Float) = tireDrop[wheel.ordinal].sample(partial)

    private fun tireRadiusScale(wheel: Wheel, partial: Float): Float =
        1f - tireDrop(wheel, partial) / TIRE_RADIUS

    fun chassisSag(partial: Float): Float {
        val (leftFront, rightFront, leftRear, rightRear) = Wheel.entries
        return (tireDrop(leftFront, partial) + tireDrop(rightFront, partial) +
            tireDrop(leftRear, partial) + tireDrop(rightRear, partial)) * .25f
    }

    fun tireChassisRotation(partial: Float): Quaternionf {
        val (lf, rf, lr, rr) = Wheel.entries
        val leftFront = tireDrop(lf, partial)
        val rightFront = tireDrop(rf, partial)
        val leftRear = tireDrop(lr, partial)
        val rightRear = tireDrop(rr, partial)
        val pitch = atan2((leftFront + rightFront - leftRear - rightRear) * .5f, (lf.z - lr.z).toFloat())
        val roll = atan2((rightFront + rightRear - leftFront - leftRear) * .5f, (lf.x - rf.x).toFloat())
        return Quaternionf().rotationX(pitch).rotateZ(roll)
    }

    private fun tireTravelCorrection(wheel: Wheel, partial: Float): Float {
        val hub = Vector3f(wheel.x.toFloat(), (TIRE_HUB_HEIGHT - rotateOffsetHeight).toFloat(), wheel.z.toFloat())
        val tiltedHeight = tireChassisRotation(partial).transform(Vector3f(hub)).y
        return chassisSag(partial) - tireDrop(wheel, partial) + hub.y - tiltedHeight
    }

    override fun getVehicleTransform(ticks: Float): Matrix4d {
        val chassis = super.getVehicleTransform(ticks)
        val sag = chassisSag(ticks)
        if (sag == 0f) return chassis
        val pivot = rotateOffsetHeight
        return chassis.translate(0.0, pivot - sag, 0.0)
            .rotate(tireChassisRotation(ticks)).translate(0.0, -pivot, 0.0)
    }

    override fun getTransformFromString(string: String?, ticks: Float): Matrix4d =
        if (string == "FrvCollision") super.getVehicleTransform(ticks) else super.getTransformFromString(string, ticks)

    // Return the same chassis box for terrain collision and projectile hit detection.
    override fun getCollisionOBBInfo(): OBBInfo? =
        obb.firstOrNull { it.transform == "FrvChassis" } ?: super.getCollisionOBBInfo()

    override fun getCollisionOBB(): OBB? = getCollisionOBBInfo()?.getOBB()

    override fun updateOBB() {
        super.updateOBB()
        val frame = getVehicleTransform(1f)
        val rotation = frame.getNormalizedRotation(Quaterniond())
        for (info in obb) {
            val box = info.getOBB()
            if (info.transform == "FrvChassis") {
                box.updateRotation(rotation)
                continue
            }
            val wheel = Wheel.forTransform(info.transform) ?: continue
            val wheelRotation = if (wheel.front) Quaterniond(rotation).rotateY(radians(steer(1f)).toDouble()) else rotation
            box.updateRotation(wheelRotation)
            val scale = tireRadiusScale(wheel, 1f)
            box.setExtents(Vector3d(info.size.x, info.size.y * scale, info.size.z * scale))
            val center = frame.point(info.position.add(0.0, tireTravelCorrection(wheel, 1f).toDouble(), 0.0))
            box.center.set(center.x, center.y, center.z)
        }
    }

    private fun aimedWheel(source: DamageSource): Wheel? {
        if (source.`is`(DamageTypeTags.IS_EXPLOSION) || source.`is`(ModDamageTypes.CUSTOM_EXPLOSION)) return null
        val direct = source.directEntity
        val start: Vec3
        val end: Vec3
        when (direct) {
            is Projectile -> {
                start = direct.position()
                val motion = direct.deltaMovement
                end = start.add(motion).add(motion.normalize().scale(.06))
            }
            is Player -> {
                start = direct.eyePosition
                end = start.add(direct.getViewVector(1f).scale(direct.getEntityReach()))
            }
            else -> return null
        }
        val from = Vector3d(start.x, start.y, start.z)
        val to = Vector3d(end.x, end.y, end.z)
        var distance = Double.POSITIVE_INFINITY
        var wheel: Wheel? = null
        for (info in obb) {
            if (info.part == OBB.Part.COLLISION) continue
            val box = info.getOBB()
            val hit = if (box.contains(start)) from else box.clip(from, to).orElse(null) ?: continue
            val depth = hit.distanceSquared(from)
            if (depth >= distance) continue
            distance = depth
            wheel = Wheel.forTransform(info.transform)
        }
        return wheel
    }

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        if (level().isClientSide || isWreck || !amount.isFinite() || amount <= 0f || isInvulnerableTo(source)) {
            return super.hurt(source, amount)
        }
        val wheel = aimedWheel(source)?.takeUnless(::tireIsFlat) ?: return super.hurt(source, amount)
        val before = tireHealth(wheel)
        val lastWheel = struckWheel
        struckWheel = wheel
        return try {
            super.hurt(source, amount) || tireHealth(wheel) < before
        } finally {
            struckWheel = lastWheel
        }
    }

    override fun onHurt(amount: Float, attacker: Entity?, send: Boolean) {
        val wheel = struckWheel
        if (!send || wheel == null || !amount.isFinite() || amount <= 0f) {
            super.onHurt(amount, attacker, send)
            return
        }
        damageTire(wheel, amount)
        if (attacker is ServerPlayer) {
            val volume = .25f + 2.75f * (amount.coerceAtMost(TIRE_MAX_HEALTH) / TIRE_MAX_HEALTH)
            attacker.connection.send(ClientboundSoundPacket(
                Holder.direct(SbwSounds.INDICATION_VEHICLE.get()), SoundSource.PLAYERS,
                attacker.x, attacker.eyeY, attacker.z, volume, .9f + random.nextFloat() * .1f, random.nextLong()
            ))
            attacker.sendPacket(ClientIndicatorMessage(3, 5))
        }
    }

    private fun damageTire(wheel: Wheel, amount: Float) {
        val before = tireHealth(wheel)
        if (before <= 0f) return
        val remaining = (before - amount).coerceAtLeast(0f)
        entityData.set(TIRE_HEALTH[wheel.ordinal], remaining)
        if (remaining == 0f) {
            val hub = getVehicleTransform(1f).point(wheel.hubOffset.add(0.0, TIRE_HUB_HEIGHT, 0.0))
            level().playSound(null, hub.x, hub.y, hub.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.NEUTRAL, .7f, .85f)
        }
    }

    fun gunReloadTime(partial: Float): Float {
        val until = entityData.get(RELOAD_AT)
        if (until < 0L) return -1f
        return (FrvGunReload.durationTicks - (until - level().gameTime) + partial).coerceIn(0f, FrvGunReload.durationTicks.toFloat()) / 20f
    }

    fun gunFeedTime(partial: Float): Float {
        val shot = entityData.get(LAST_GUN_SHOT)
        if (shot < 0L) return -1f
        val seconds = (level().gameTime - shot + partial) / 20f
        return if (seconds in 0f..<.08f) seconds else -1f
    }

    fun isGunner(entity: Entity) = getNthEntity(GUNNER_SEAT) === entity

    override fun defineSynchedData() {
        super.defineSynchedData()
        entityData.define(GUN_YAW, 0f)
        entityData.define(GUN_PITCH, 0f)
        entityData.define(GUN_RECOIL_YAW, 0f)
        entityData.define(GUN_RECOIL_PITCH, 0f)
        entityData.define(GUN_AMMO, BELT_CAPACITY)
        entityData.define(GUN_RESERVE, SPARE_BELTS)
        entityData.define(GUN_RATE, DEFAULT_RATE)
        entityData.define(RELOAD_AT, -1L)
        entityData.define(LAST_GUN_SHOT, -1L)
        entityData.define(LIGHTS_ON, false)
        entityData.define(GUN_IMPACT, CompoundTag())
        entityData.define(WINDOW_AIM_SEATS, 0)
        for (accessor in TIRE_HEALTH) entityData.define(accessor, TIRE_MAX_HEALTH)
    }

    private fun windowSeat(entity: Entity): Int =
        getSeatIndex(entity).takeIf { it in 1 until GUNNER_SEAT } ?: -1

    fun windowSide(entity: Entity): Int = when (windowSeat(entity)) {
        2 -> 1
        1, 3 -> -1
        else -> 0
    }

    fun passengerWindowLean(entity: Entity, partial: Float): Float {
        val index = windowSeat(entity)
        return if (index >= 0 && windowRider[index] == entity.id) {
            Mth.lerp(partial, previousWindowLean[index], windowLean[index])
        } else 0f
    }

    private fun windowOffset(entity: Entity, lean: Float) =
        Vec3(windowSide(entity) * WINDOW_LEAN_DISTANCE * lean, WINDOW_LEAN_RISE * lean, 0.0)

    private fun canAimFromWindow(player: Player): Boolean {
        if (!player.isAlive || player.isSpectator || isWreck) return false
        val stack = player.mainHandItem
        return stack.item is GunItem || (ModList.get().isLoaded("tacz") && TaczShieldAim.isGun(stack))
    }

    internal fun setWindowAimInput(player: Player, aiming: Boolean): Boolean {
        val index = windowSeat(player)
        if (index < 0) return false
        val active = aiming && canAimFromWindow(player)
        if ((windowAimRider[index] === player) == active) return false
        windowAimRider[index] = player.takeIf { active }
        // Start the render transition on the input frame, before the next entity tick.
        if (active && level().isClientSide && passengerWindowLean(player, 1f) == 0f) {
            windowRider[index] = player.id
            previousWindowLean[index] = 0f
            windowLean[index] = minOf(WINDOW_LEAN_STEP, windowClearance(player))
        }
        return true
    }

    private fun tickWindowSeats() {
        val client = level().isClientSide
        val synced = entityData.get(WINDOW_AIM_SEATS)
        var aimingSeats = 0
        for (index in 1 until GUNNER_SEAT) {
            val player = getNthEntity(index) as? Player
            val id = player?.id ?: -1
            if (windowRider[index] != id) {
                windowRider[index] = id
                windowLean[index] = 0f
            }

            if (windowAimRider[index] !== player || player == null || !canAimFromWindow(player)) {
                windowAimRider[index] = null
            }
            val aiming = player != null && player.isAlive && !isWreck &&
                if (client && !player.isLocalPlayer) synced and (1 shl index) != 0
                else windowAimRider[index] === player
            previousWindowLean[index] = windowLean[index]
            windowReturn[index] = 0f
            if (aiming) {
                aimingSeats = aimingSeats or (1 shl index)
                windowLean[index] = minOf(windowLean[index] + WINDOW_LEAN_STEP, windowClearance(player))
            } else {
                val before = windowLean[index]
                val after = (before - .35f).coerceAtLeast(0f)
                windowLean[index] = after
                if (client && !isWreck && player?.isLocalPlayer == true && before > 0f) {
                    windowReturn[index] = (before - after) / before
                }
            }
        }
        if (!client) entityData.set(WINDOW_AIM_SEATS, aimingSeats)
    }

    private fun windowClearance(player: Player): Float {
        val seat = cabinSeat(player) ?: return 0f
        val frame = getTransformFromString(seat.transform)
        val offset = windowOffset(player, 1f)
        val margin = offset.normalize().scale(.16)
        var clearance = 1.0
        val eyeHeight = player.eyeHeight + VehicleConfig.getPassengerYOffset(player.type)
        for (height in doubleArrayOf(eyeHeight - .44, eyeHeight)) {
            val start = frame.point(seat.position).add(0.0, height, 0.0)
            val end = frame.point(seat.position.add(offset).add(margin)).add(0.0, height, 0.0)
            val hit = level().clip(ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
            if (hit.type != HitResult.Type.MISS) {
                clearance = minOf(clearance, (start.distanceTo(hit.location) - .16) / offset.length())
            }
        }
        return clearance.coerceIn(0.0, 1.0).toFloat()
    }

    override fun positionRider(passenger: Entity, callback: MoveFunction) {
        val lean = passengerWindowLean(passenger, 1f)
        val seat = (passenger as? Player)?.let(::cabinSeat)
        if (lean == 0f || seat == null || !hasPassenger(passenger)) {
            super.positionRider(passenger, callback)
            return
        }
        // Move the firing origin with the window pose on the server as well as the client.
        passengerPos(passenger, callback, seat.position.add(windowOffset(passenger, lean)), seat.transform)
    }

    override fun interactAt(player: Player, hitPos: Vec3, hand: InteractionHand): InteractionResult {
        val hit = getVehicleTransform(1f).invert().point(position().add(hitPos))
        if (hit.z > -.94 || getNthEntity(GUNNER_SEAT) != null || player.vehicle === this) {
            return super.interactAt(player, hitPos, hand)
        }
        val previous = entityIndexOverride
        entityIndexOverride = Function { if (it === player) GUNNER_SEAT else previous?.apply(it) ?: -1 }
        return try {
            interact(player, hand)
        } finally {
            entityIndexOverride = previous
        }
    }

    override fun copyEntityData(entity: Entity) {
        super.copyEntityData(entity)
        if (entity is LivingEntity && isGunner(entity)) {
            limitGunnerView(entity)
            entity.yBodyRot = EmplacementAimMath.angles(gunDirection(1f)).x
        } else {
            if (usingWindowView(entity)) limitWindowView(entity)
            returnWindowView(entity)
        }
    }

    private fun returnWindowView(entity: Entity) {
        if (entity !is Player || !level().isClientSide || !entity.isLocalPlayer) return
        val index = windowSeat(entity)
        if (index < 0 || windowReturn[index] <= 0f) return
        val fraction = windowReturn[index]
        windowReturn[index] = 0f
        val facing = EmplacementAimMath.angles(getTransformDirection(1f, entity))
        val forward = 90f * windowSide(entity)
        val center = facing.x - forward
        // Follow the outward arc back to the front, even when looking behind the car.
        val current = Mth.wrapDegrees(entity.yRot - center)
        entity.yRot += (forward - current) * fraction
        entity.xRot = Mth.lerp(fraction, entity.xRot, facing.y)
        entity.yHeadRot = entity.yRot
    }

    override fun onPassengerTurned(entity: Entity) {
        when {
            isGunner(entity) -> limitGunnerView(entity)
            usingWindowView(entity) -> limitWindowView(entity)
            else -> super.onPassengerTurned(entity)
        }
    }

    private fun usingWindowView(entity: Entity): Boolean {
        val index = windowSeat(entity)
        return !isWreck && index >= 0 &&
            (windowAimRider[index] === entity || passengerWindowLean(entity, 1f) > 0f)
    }

    private fun limitWindowView(entity: Entity) {
        val player = entity as? Player ?: return
        val seat = cabinSeat(player) ?: return
        val facing = EmplacementAimMath.angles(getTransformDirection(1f, entity))
        // Positive Minecraft yaw turns toward negative local X. Center the arc on this window.
        val center = facing.x - 90f * windowSide(entity)
        val yaw = Mth.wrapDegrees(entity.yRot - center)
        val yawCorrection = yaw.coerceIn(-WINDOW_VIEW_HALF_ARC, WINDOW_VIEW_HALF_ARC) - yaw
        val pitch = Mth.wrapDegrees(entity.xRot - facing.y)
        val pitchCorrection = pitch.coerceIn(-seat.maxPitch, -seat.minPitch) - pitch
        entity.yRotO += yawCorrection
        entity.yRot += yawCorrection
        entity.xRotO += pitchCorrection
        entity.xRot += pitchCorrection
    }

    internal fun gunnerViewAngles(entity: Entity, partial: Float): Vec2 {
        // A mounted player's view vector reads head yaw, which has not followed the mouse in Entity.turn yet.
        val yaw = Mth.rotLerp(partial, entity.yRotO, entity.yRot)
        return localGunAim(EmplacementAimMath.direction(yaw, entity.getViewXRot(partial)), partial)
    }

    private fun limitGunnerView(entity: Entity) {
        val angles = EmplacementAimMath.angles(gunDirection(1f, gunnerViewAngles(entity, 1f)))
        val yaw = Mth.wrapDegrees(angles.x - entity.yRot)
        val pitch = angles.y - entity.xRot
        entity.yRotO += yaw
        entity.yRot += yaw
        entity.xRotO += pitch
        entity.xRot += pitch
    }

    override fun getGunData(name: String): GunData? {
        if (name != GUN_NAME) return super.getGunData(name)
        return mountedGunData.also { if (it.ammo.get() != gunAmmo) it.ammo.set(gunAmmo) }
    }

    override fun getSelectedWeapon(seatIndex: Int) =
        if (seatIndex == GUNNER_SEAT) 0 else super.getSelectedWeapon(seatIndex)

    override fun getGunData(seatIndex: Int): GunData? = getGunData(seatIndex, getSelectedWeapon(seatIndex))

    override fun vehicleWeaponRpm(living: LivingEntity?) =
        if (living != null && isGunner(living)) gunRate else super.vehicleWeaponRpm(living)

    fun canFireMountedGun() = !isWreck && !gunReloading && gunAmmo > 0

    fun requestGunReload(player: Player) {
        if (level().isClientSide || !isGunner(player) || !player.isAlive || player.isSpectator ||
            isWreck || gunReloading || gunAmmo >= BELT_CAPACITY || (gunReserve <= 0 && !player.isCreative)) return
        freeGunReload = player.isCreative
        fireRequester = null
        entityData.set(RELOAD_AT, level().gameTime + FrvGunReload.durationTicks)
    }

    override fun vehicleShoot(living: LivingEntity?, uuid: UUID?, targetPos: Vec3?) {
        val player = living as? Player ?: return
        if (level().isClientSide || player.vehicle !== this || !isGunner(player) || !player.isAlive ||
            player.isSpectator || !canFireMountedGun()) return
        fireRequester = player
        lastFireRequest = level().gameTime
    }

    override fun vehicleShoot(living: LivingEntity?, weaponName: String, targetPos: Vec3?) {
        if (weaponName == GUN_NAME) vehicleShoot(living, null as UUID?, targetPos)
    }

    override fun vehicleShoot(living: LivingEntity?, weaponName: String, uuid: UUID?, targetPos: Vec3?) {
        if (weaponName == GUN_NAME) vehicleShoot(living, uuid, targetPos)
    }

    fun acceptGunInput(player: Player, yaw: Float, pitch: Float, vehicleDirection: Vec3, changeRate: Boolean, optic: Boolean) {
        if (isWreck || !isGunner(player) || !yaw.isFinite() || !pitch.isFinite()) return
        if (!vehicleDirection.x.isFinite() || !vehicleDirection.y.isFinite() || !vehicleDirection.z.isFinite()) return
        gunnerRequest = player
        lastGunInput = level().gameTime
        // Older clients only supply world angles. New clients send the same local aim used by the camera.
        requestedAim = if (vehicleDirection.lengthSqr() > 1e-6) {
            clampGunAim(EmplacementAimMath.angles(vehicleDirection))
        } else {
            localGunAim(EmplacementAimMath.direction(Mth.wrapDegrees(yaw), pitch.coerceIn(-90f, 90f)), 1f)
        }
        wantsOptic = optic
        if (changeRate) entityData.set(GUN_RATE, (entityData.get(GUN_RATE) + 1) % FIRE_RATES.size)
    }

    private fun localGunAim(direction: Vec3, partial: Float): Vec2 {
        val local = getVehicleTransform(partial).invert()
            .transformDirection(Vector3d(direction.x, direction.y, direction.z))
        return clampGunAim(EmplacementAimMath.angles(Vec3(local.x, local.y, local.z)))
    }

    private fun clampGunAim(angles: Vec2) = Vec2(
        angles.x.coerceIn(-TRAVERSE_LIMIT, TRAVERSE_LIMIT),
        angles.y.coerceIn(-TRAVERSE_LIMIT, GUN_DEPRESSION_LIMIT),
    )


    fun gunRecoil(partial: Float): Vec2 {
        if (!level().isClientSide) return Vec2(entityData.get(GUN_RECOIL_YAW), entityData.get(GUN_RECOIL_PITCH))
        return Vec2(Mth.lerp(partial, previousGunRecoil.x, currentGunRecoil.x),
            Mth.lerp(partial, previousGunRecoil.y, currentGunRecoil.y))
    }

    private fun gunAimAngles(partial: Float): Vec2 = when {
        !level().isClientSide -> Vec2(entityData.get(GUN_YAW), entityData.get(GUN_PITCH))
        else -> Vec2(Mth.lerp(partial, previousGunAngles.x, currentGunAngles.x),
            Mth.lerp(partial, previousGunAngles.y, currentGunAngles.y))
    }

    fun gunAngles(partial: Float): Vec2 {
        val aim = gunAimAngles(partial)
        val recoil = gunRecoil(partial)
        return Vec2(aim.x + recoil.x, aim.y + recoil.y)
    }

    private fun gunYawTransform(partial: Float, yaw: Float): Matrix4d = getVehicleTransform(partial)
        .translate(0.0, heave(partial).toDouble(), 0.0)
        .translate(YAW_PIVOT.x, YAW_PIVOT.y, YAW_PIVOT.z)
        .rotateY(-Math.toRadians(yaw.toDouble()))

    private fun gunTransform(partial: Float, angles: Vec2 = gunAngles(partial)): Matrix4d =
        gunYawTransform(partial, angles.x)
            .translate(PITCH_PIVOT.x - YAW_PIVOT.x, PITCH_PIVOT.y - YAW_PIVOT.y, PITCH_PIVOT.z - YAW_PIVOT.z)
            .rotateX(Math.toRadians(angles.y.toDouble()))

    private fun Matrix4d.point(value: Vec3): Vec3 =
        transformPosition(Vector3d(value.x, value.y, value.z)).let { Vec3(it.x, it.y, it.z) }

    fun gunMuzzle(partial: Float): Vec3 = gunTransform(partial).point(MUZZLE.subtract(PITCH_PIVOT))

    @OnlyIn(Dist.CLIENT)
    override fun getCameraPosition(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): Vec3? {
        if (isFirstPerson && !isWreck) {
            if (isGunner(player)) {
                return gunnerEye(partialTicks, player, gunnerViewAngles(player, partialTicks))
            }
            cabinSeat(player)?.let { seat ->
                // Keep the sight line between the window frame and dashboard as the cab moves.
                val lean = passengerWindowLean(player, partialTicks)
                val frame = getTransformFromString(seat.transform, partialTicks)
                val seatedEye = frame.point(seat.position.add(0.0, CABIN_EYE_ABOVE_SEAT + heave(partialTicks), 0.0))
                if (lean == 0f) return seatedEye
                val outsideEye = frame.point(seat.position.add(windowOffset(player, 1f)))
                    .add(0.0, player.eyeHeight + VehicleConfig.getPassengerYOffset(player.type), 0.0)
                return seatedEye.lerp(outsideEye, lean.toDouble())
            }
        }
        return super.getCameraPosition(partialTicks, player, zoom, isFirstPerson)
    }

    private fun cabinSeat(player: Player) =
        getSeatIndex(player).takeIf { it in 0 until GUNNER_SEAT }?.let { computed().seats().getOrNull(it) }

    private fun gunnerEye(partial: Float, player: Player, angles: Vec2): Vec3 {
        val frame = gunYawTransform(partial, angles.x)
        val eye = frame.point(GUNNER_EYE.subtract(YAW_PIVOT))
        if (angles.y <= 0f) return eye

        // Raise the eye slightly during depression to clear the cabin.
        val t = (angles.y / GUN_DEPRESSION_LIMIT).toDouble().coerceIn(0.0, 1.0)
        val lean = t * t * (3.0 - 2.0 * t)
        val offset = GUNNER_DOWNWARD_LEAN.scale(lean)
        val leanedEye = frame.point(GUNNER_EYE.add(offset).subtract(YAW_PIVOT))
        val obstruction = level().clip(ClipContext(eye, leanedEye, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
        if (obstruction.type == HitResult.Type.MISS) return leanedEye

        val distance = (eye.distanceTo(obstruction.location) - .12).coerceAtLeast(0.0)
        return eye.add(leanedEye.subtract(eye).normalize().scale(distance))
    }

    @OnlyIn(Dist.CLIENT)
    override fun getCameraRotation(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): Vec2? {
        if (isFirstPerson && !isWreck) {
            if (isGunner(player)) {
                return EmplacementAimMath.angles(gunDirection(partialTicks, gunnerViewAngles(player, partialTicks)))
            }
            if (cabinSeat(player) != null) {
                // SBW skips vanilla camera setup when a custom position is supplied.
                val useWindowYaw = usingWindowView(player) || passengerWindowLean(player, partialTicks) > 0f
                val yaw = if (useWindowYaw) Mth.rotLerp(partialTicks, player.yRotO, player.yRot)
                    else player.getViewYRot(partialTicks)
                return Vec2(yaw, player.getViewXRot(partialTicks))
            }
        }
        return super.getCameraRotation(partialTicks, player, zoom, isFirstPerson)
    }

    fun gunDirection(partial: Float, angles: Vec2 = gunAngles(partial)): Vec3 = gunTransform(partial, angles)
        .transformDirection(Vector3d(0.0, 0.0, 1.0)).let { Vec3(it.x, it.y, it.z).normalize() }

    private data class GunShot(val muzzle: Vec3, val direction: Vec3, val inheritedVelocity: Vec3)

    private fun gunShot(player: Player, partial: Float, data: GunData): GunShot {
        val angles = gunAngles(partial)
        val muzzle = gunMuzzle(partial)
        val bore = gunDirection(partial, angles)
        val inheritedVelocity = chassisVelocity()
        val muzzleSpeed = data.get(GunProp.VELOCITY).toFloat().toDouble()
        if (muzzleSpeed <= 1e-6) return GunShot(muzzle, bore, inheritedVelocity)

        // Keep mechanical lag and recoil on the sight line. Zero the physical muzzle
        // against that line at the target distance to account for the offset seat.
        val eye = gunnerEye(partial, player, angles)
        val rangePoint = EmplacementAimTrace.trace(this, eye, bore)
        val depth = maxOf(rangePoint.subtract(muzzle).dot(bore), MIN_GUN_ZERO_DEPTH)
        val target = eye.add(bore.scale(muzzle.subtract(eye).dot(bore) + depth))
        val offset = target.subtract(muzzle)
        val gravity = data.get(GunProp.GRAVITY).toFloat().toDouble()
        var flightTicks = offset.length() / muzzleSpeed
        var direction = bore
        repeat(4) {
            // Invert SBW's move-then-gravity integration for the current flight time.
            val wholeTicks = floor(flightTicks)
            val drop = gravity * wholeTicks * ((wholeTicks - 1.0) * .5 + flightTicks - wholeTicks)
            val relative = offset.subtract(inheritedVelocity.scale(flightTicks)).add(0.0, drop, 0.0)
            direction = relative.normalize()
            flightTicks = relative.length() / muzzleSpeed
        }
        return GunShot(muzzle, direction, inheritedVelocity)
    }

    internal fun gunReticlePoint(player: Player, partial: Float, camera: Vec3): Vec3 {
        val firedAt = entityData.get(LAST_GUN_SHOT)
        val shotAge = level().gameTime - firedAt
        val holdTicks = ceil(1200.0 / gunRate).toLong() + 1L
        if (firedAt >= 0L && shotAge in 0L..<holdTicks) {
            val impact = entityData.get(GUN_IMPACT)
            if (impact.contains("Gunner") && impact.getInt("Gunner") == player.id) {
                val point = Vec3(impact.getDouble("X"), impact.getDouble("Y"), impact.getDouble("Z"))
                val aim = gunAimAngles(partial)
                val firedDirection = gunDirection(partial, Vec2(
                    aim.x + impact.getFloat("RecoilYaw"), aim.y + impact.getFloat("RecoilPitch")))
                val liveDirection = gunDirection(partial)
                // Keep the shot's zeroed point, but show the live kick and recovery in the sight.
                val kick = Quaterniond().rotationTo(firedDirection.x, firedDirection.y, firedDirection.z,
                    liveDirection.x, liveDirection.y, liveDirection.z)
                val delta = point.subtract(camera)
                val offset = kick.transform(Vector3d(delta.x, delta.y, delta.z))
                return camera.add(offset.x, offset.y, offset.z)
            }
        }
        val data = mountedGunData
        return gunImpactPoint(gunShot(player, partial, data), data)
    }

    private fun gunImpactPoint(shot: GunShot, data: GunData): Vec3 {
        val speed = data.get(GunProp.VELOCITY).toFloat().toDouble()
        val gravity = data.get(GunProp.GRAVITY).toFloat().toDouble()
        var motion = shot.direction.scale(speed).add(shot.inheritedVelocity)
        var point = shot.muzzle
        var remaining = EmplacementAimMath.RANGE
        // Trace the same piecewise path as the projectile. This also catches a wall
        // at the gun even when the offset gunner camera can see past it.
        repeat(40) {
            val step = minOf(motion.length(), remaining)
            if (step <= 1e-6) return point
            val next = EmplacementAimTrace.trace(this, point, motion, step)
            if (point.distanceToSqr(next) < step * step - 1e-8) return next
            point = next
            remaining -= step
            motion = motion.add(0.0, -gravity, 0.0)
        }
        return point
    }

    private fun chassisVelocity(): Vec3 {
        val velocity = position().subtract(Vec3(xo, yo, zo))
        return if (velocity.lengthSqr() <= 9.0) velocity else Vec3.ZERO
    }

    private fun tickGun(server: ServerLevel) {
        val now = server.gameTime
        val operator = getNthEntity(GUNNER_SEAT) as? Player
        if (gunnerRequest !== operator || now - lastGunInput > 5L) gunnerRequest = null
        if (fireRequester !== operator || now - lastFireRequest > 4L) fireRequester = null
        val controlling = !isWreck && operator != null && operator === gunnerRequest
        val local = if (controlling) requestedAim else Vec2.ZERO
        entityData.set(GUN_YAW, EmplacementAimMath.follow(
            entityData.get(GUN_YAW), local.x, false, ergonomics = GUN_ERGONOMICS))
        entityData.set(GUN_PITCH, EmplacementAimMath.follow(
            entityData.get(GUN_PITCH), local.y, false, ergonomics = GUN_ERGONOMICS))
        for (axis in RECOIL_AXES) {
            val remaining = entityData.get(axis) * RECOIL_REMAINING_PER_TICK
            entityData.set(axis, if (abs(remaining) < .01f) 0f else remaining)
        }
        if (isWreck) return

        val reloadAt = entityData.get(RELOAD_AT)
        if (reloadAt >= 0L) {
            if (now >= reloadAt) {
                entityData.set(GUN_AMMO, BELT_CAPACITY)
                if (!freeGunReload) entityData.set(GUN_RESERVE, gunReserve - 1)
                freeGunReload = false
                entityData.set(RELOAD_AT, -1L)
            } else {
                val elapsed = now - (reloadAt - FrvGunReload.durationTicks)
                FrvGunReload.soundsByTick[elapsed]?.forEach { cue ->
                    val receiver = gunTransform(1f).point(Vec3.ZERO)
                    val sound = ModSounds.EVENTS.getValue(cue).get()
                    server.playSound(null, receiver.x, receiver.y, receiver.z, sound, SoundSource.NEUTRAL, 1f, 1f)
                }
            }
        }
        if (operator == null || !controlling || operator !== fireRequester ||
            now + .5 < nextShot || !canFireMountedGun()) return
        fireRequester = null
        val data = getGunData(GUN_NAME) ?: return
        val shot = gunShot(operator, 1f, data)
        data.shoot(ShootParameters(this, operator, server, shot.muzzle, shot.direction,
            data, data.get(GunProp.SPREAD), wantsOptic, null, null))
    }

    fun fireMountedGun(parameters: ShootParameters): Boolean {
        val operator = parameters.shooter as? Player ?: return false
        val server = parameters.level
        val now = server.gameTime
        if (operator.vehicle !== this || !isGunner(operator) || !operator.isAlive || operator.isSpectator ||
            now + .5 < nextShot || !canFireMountedGun() || !fireGun(parameters, operator)) return false
        val recoilScale = RECOIL_DEGREES_PER_UNIT * PRONE_RECOIL_MULTIPLIER * gunRate / FIRE_RATES[DEFAULT_RATE]
        val horizontalKick = (server.random.nextFloat() * 2f - 1f) * RECOIL_DRIFT_YAW * recoilScale
        val verticalKick = -RECOIL_DRIFT_PITCH * recoilScale
        if (abs(horizontalKick) >= abs(entityData.get(GUN_RECOIL_YAW))) {
            entityData.set(GUN_RECOIL_YAW, horizontalKick)
        }
        entityData.set(GUN_RECOIL_PITCH, minOf(entityData.get(GUN_RECOIL_PITCH), verticalKick))
        val interval = 1200.0 / gunRate
        nextShot = (if (now - nextShot < 1.0) nextShot else now.toDouble()) + interval
        entityData.set(LAST_GUN_SHOT, now)
        entityData.set(GUN_AMMO, gunAmmo - 1)
        if (gunAmmo == 0) requestGunReload(operator)
        return true
    }

    private fun fireGun(parameters: ShootParameters, owner: Player): Boolean {
        val server = parameters.level
        val muzzle = parameters.shootPosition
        val direction = parameters.shootDirection
        val bullet = ModEntities.SENTRY_BULLET.get().create(server) as? SentryBulletEntity ?: return false
        bullet.owner = owner
        bullet.emitterId = id
        bullet.setPos(muzzle)
        bullet.setDamage(parameters.data.get(GunProp.DAMAGE).toFloat())
        bullet.setCustomGravity(parameters.data.get(GunProp.GRAVITY).toFloat())
        bullet.shoot(direction.x, direction.y, direction.z,
            parameters.data.get(GunProp.VELOCITY).toFloat(), parameters.spread.toFloat())
        val inheritedVelocity = chassisVelocity()
        bullet.deltaMovement = bullet.deltaMovement.add(inheritedVelocity)
        // Capture the zeroed trajectory before spread and before the next recoil impulse.
        val impact = gunImpactPoint(GunShot(muzzle, direction, inheritedVelocity), parameters.data)
        if (!server.addFreshEntity(bullet)) return false
        val recoil = gunRecoil(1f)
        entityData.set(GUN_IMPACT, CompoundTag().apply {
            putInt("Gunner", owner.id)
            putFloat("RecoilYaw", recoil.x)
            putFloat("RecoilPitch", recoil.y)
            putDouble("X", impact.x)
            putDouble("Y", impact.y)
            putDouble("Z", impact.z)
        })
        ModSounds.EVENTS["frv_hmg_fire"]?.let {
            server.playSound(null, muzzle.x, muzzle.y, muzzle.z, it.get(), SoundSource.NEUTRAL, 1f, 1f)
        }
        val frame = gunTransform(1f)
        val port = frame.point(CASING_PORT.subtract(PITCH_PIVOT))
        val kick = frame.transformDirection(Vector3d(.27, .15, -.06))
        val casing = Vec3(kick.x, kick.y, kick.z).add(chassisVelocity())
        server.sendParticles(ModParticles.MACHINE_GUN_CASING.get(), port.x, port.y, port.z,
            0, casing.x, casing.y, casing.z, 1.0)
        return true
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        super.addAdditionalSaveData(tag)
        tag.put("FrvTires", CompoundTag().apply {
            for (wheel in Wheel.entries) putFloat(wheel.name, tireHealth(wheel))
        })
        tag.putInt("FrvGunAmmo", gunAmmo)
        tag.putInt("FrvGunReserve", gunReserve)
        tag.putInt("FrvGunRate", entityData.get(GUN_RATE))
        tag.putLong("FrvGunReloadAt", entityData.get(RELOAD_AT))
        if (freeGunReload && gunReloading) tag.putBoolean("FrvGunReloadFree", true)
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        super.readAdditionalSaveData(tag)
        val tires = tag.getCompound("FrvTires")
        for (wheel in Wheel.entries) {
            val health = tires.getFloat(wheel.name)
            if (tires.contains(wheel.name) && health.isFinite()) {
                entityData.set(TIRE_HEALTH[wheel.ordinal], health.coerceIn(0f, TIRE_MAX_HEALTH))
            }
            tireDrop[wheel.ordinal].reset(if (tireIsFlat(wheel)) FLAT_TIRE_DROP else 0f)
        }
        if (!tag.contains("FrvGunAmmo")) return
        entityData.set(GUN_AMMO, tag.getInt("FrvGunAmmo").coerceIn(0, BELT_CAPACITY))
        entityData.set(GUN_RESERVE, tag.getInt("FrvGunReserve").coerceIn(0, SPARE_BELTS))
        if (tag.contains("FrvGunRate")) entityData.set(GUN_RATE, tag.getInt("FrvGunRate").coerceIn(FIRE_RATES.indices))
        val reloadAt = if (tag.contains("FrvGunReloadAt")) tag.getLong("FrvGunReloadAt") else -1L
        val savedFreeReload = tag.getBoolean("FrvGunReloadFree")
        val resumeReload = reloadAt >= 0L && gunAmmo < BELT_CAPACITY && (gunReserve > 0 || savedFreeReload)
        freeGunReload = resumeReload && savedFreeReload
        entityData.set(RELOAD_AT, if (resumeReload) reloadAt else -1L)
    }

    companion object {
        const val GUNNER_SEAT = 4
        @JvmStatic
        fun isDriving(entity: Entity?): Boolean {
            val vehicle = entity?.vehicle as? FrvEntity ?: return false
            return vehicle.getNthEntity(0) === entity
        }

        private const val WINDOW_LEAN_STEP = .28f
        private const val WINDOW_VIEW_HALF_ARC = 135f
        private const val WINDOW_LEAN_DISTANCE = 1.02
        const val WINDOW_LEAN_RISE = .10
        private const val CABIN_EYE_ABOVE_SEAT = 1.50
        const val BELT_CAPACITY = 100
        private const val SPARE_BELTS = 4
        private const val DEFAULT_RATE = 1
        private val FIRE_RATES = intArrayOf(450, 600, 750)
        private const val GUN_ERGONOMICS = 30.0
        // FRV weapon drift, scaled by the original prone multiplier and the selected rate.
        private const val RECOIL_DRIFT_YAW = 20f
        private const val RECOIL_DRIFT_PITCH = 30f
        private const val PRONE_RECOIL_MULTIPLIER = .4f
        private const val RECOIL_DEGREES_PER_UNIT = .05f
        private const val RECOIL_REMAINING_PER_TICK = .68f
        private const val TRAVERSE_LIMIT = 45f
        private const val GUN_DEPRESSION_LIMIT = 20f
        private const val GUN_NAME = "frv_hmg"
        private const val MIN_GUN_ZERO_DEPTH = 6.0
        private val YAW_PIVOT = Vec3(0.0, 35.1274 / 16, -9.98886 / 16)
        private val PITCH_PIVOT = Vec3(0.0, 38.39866 / 16, -8.82124 / 16)
        private val MUZZLE = Vec3(0.0, 2.592, .407)
        // Center of the upper receiver window on the gunner's left, in the muzzle's chassis frame.
        private val CASING_PORT = Vec3(.76 / 16, 42.40 / 16, -4.70 / 16)
        private val LAST_GUN_SHOT = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.LONG)
        private val LIGHTS_ON = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val GUN_IMPACT = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.COMPOUND_TAG)
        private const val TIRE_MAX_HEALTH = 40f
        private const val TIRE_RADIUS = .588f
        private const val TIRE_HUB_HEIGHT = .599
        private const val WHEEL_RIM_RADIUS = .339f
        private const val FLAT_TIRE_DROP = TIRE_RADIUS - WHEEL_RIM_RADIUS
        private const val FLAT_TIRE_GRIP = .32
        private val TIRE_HEALTH = Array(Wheel.entries.size) {
            SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.FLOAT)
        }
        private const val LIGHTS_ON_BELOW = 8
        private const val LIGHTS_OFF_AT = 10
        private val GUNNER_EYE = Vec3(0.0, 2.80, -1.54)
        private val GUNNER_DOWNWARD_LEAN = Vec3(0.0, .32, .18)
        private val WINDOW_AIM_SEATS = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.INT)
        private val GUN_YAW = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.FLOAT)
        private val GUN_PITCH = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.FLOAT)
        private val GUN_RECOIL_YAW = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.FLOAT)
        private val GUN_RECOIL_PITCH = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.FLOAT)
        private val RECOIL_AXES = arrayOf(GUN_RECOIL_YAW, GUN_RECOIL_PITCH)
        private val GUN_AMMO = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.INT)
        private val GUN_RESERVE = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.INT)
        private val GUN_RATE = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.INT)
        private val RELOAD_AT = SynchedEntityData.defineId(FrvEntity::class.java, EntityDataSerializers.LONG)
    }

    enum class Wheel(val side: String, val front: Boolean, val x: Double) {
        LEFT_FRONT("l", true, 1.184),
        RIGHT_FRONT("r", true, -1.184),
        LEFT_REAR("l", false, 1.184),
        RIGHT_REAR("r", false, -1.184);

        val z = if (front) 1.704 else -1.648
        val axle = if (front) "front" else "rear"
        val arm = if (front) "f" else "b"
        val hubOffset = Vec3(x, 0.0, z)
        val transform = "FrvTire" + name

        companion object {
            private val byTransform = entries.associateBy { it.transform }

            fun forTransform(transform: String?) = byTransform[transform]
        }
    }

    fun suspension(wheel: Wheel, partial: Float) =
        wheelTravel[wheel.ordinal].sample(partial) + tireTravelCorrection(wheel, partial)
    fun heave(partial: Float): Float {
        val offset = bodyTravel.sample(partial)
        // Riders use the physical seat transform. Keep the extra visual travel within the seat clearance.
        return if (isVehicle) offset.coerceIn(-.02f, .02f) else offset
    }
    fun steer(partial: Float) = Mth.lerp(partial, previousSteering, steering)

    fun wheelSpin(wheel: Wheel, partial: Float) =
        Mth.lerp(partial, previousWheelAngle[wheel.ordinal], wheelAngle[wheel.ordinal])

    private fun tickWheelSpin() {
        val pos = position()
        val yaw = getYaw(1f)
        val previous = lastWheelPosition
        lastWheelPosition = pos
        val previousYaw = lastWheelYaw
        lastWheelYaw = yaw
        // Entity corrections can relocate the chassis without rolling its wheels.
        val oldPosition = previous?.takeIf { pos.distanceToSqr(it) < 16.0 }
        for (wheel in Wheel.entries) {
            val index = wheel.ordinal
            val angle = wheelAngle[index] % (2 * PI).toFloat()
            previousWheelAngle[index] = angle
            wheelAngle[index] = angle
            if (oldPosition == null) continue
            val hub = pos.add(wheel.hubOffset.yRot(radians(-yaw)))
            val oldHub = oldPosition.add(wheel.hubOffset.yRot(radians(-previousYaw)))
            val wheelYaw = previousYaw + Mth.wrapDegrees(yaw - previousYaw) * .5f -
                if (wheel.front) steer(.5f) else 0f
            val forward = Vec3.directionFromRotation(0f, wheelYaw)
            wheelAngle[index] += (hub.subtract(oldHub).dot(forward) / (TIRE_RADIUS * tireRadiusScale(wheel, 1f))).toFloat()
        }
    }

    private fun tickSuspension() {
        val chassis = Quaternionf().rotationYXZ(radians(-getYaw(1f)), radians(getPitch(1f)), radians(getRoll(1f)))
        val pivot = rotateOffsetHeight
        val grounded = onGround()
        var average = 0f
        for (wheel in Wheel.entries) {
            val offset = chassis.transform(Vector3f(wheel.x.toFloat(), (.012 - pivot).toFloat(), wheel.z.toFloat()))
            val sole = position().add(offset.x.toDouble(), pivot + offset.y, offset.z.toDouble())
            val hit = level().clip(ClipContext(sole.add(0.0, .50, 0.0), sole.add(0.0, -.57, 0.0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
            val target = if (hit.type == HitResult.Type.BLOCK) (hit.location.y - sole.y).toFloat() else -.20f
            wheelTravel[wheel.ordinal].update(target.coerceIn(-.21f, .23f), .24f)
            average += wheelTravel[wheel.ordinal].position
        }
        val landing = if (grounded && !wasGrounded) (-lastVerticalSpeed * .24).coerceIn(0.0, .14).toFloat() else 0f
        bodyTravel.update((if (grounded) average * .095f else .035f) - landing, .14f)
        wasGrounded = grounded
        lastVerticalSpeed = deltaMovement.y
    }

    private fun tickSteering() {
        previousSteering = steering
        val input = (if (leftInputDown) 1 else 0) - (if (rightInputDown) 1 else 0)
        val yawChange = Mth.wrapDegrees(getYaw(1f) - getYaw(0f))
        val direction = if (backInputDown) -1f else 1f
        val target = if (input != 0) 24f * input
            else if (abs(yawChange) > .05f) (-yawChange * 5f * direction).coerceIn(-24f, 24f)
            else 0f
        steering = Mth.lerp(.35f, steering, target)
    }

    private fun radians(degrees: Float) = degrees * (PI / 180).toFloat()

    override fun hasEnergyStorage() = false

    override val maxEnergy: Int get() = 0

    // SBW's wheel engine queries available power and consumes it every tick.
    override var energy: Int
        get() = Int.MAX_VALUE
        set(_) {}

    override fun consumeEnergy(amount: Int) {}

    override fun engineRunning() = !isWreck && (getNthEntity(0) != null || super.engineRunning())

    override fun terrainCompact(positions: MutableList<Vec3>) {
        val world = level()
        if (world is ServerLevel) {
            // SBW checks the center chunk, but its terrain and shape queries can reach across the edge.
            // Only fit the chassis to the ground when the whole footprint is already available.
            val footprint = boundingBox.inflate(1.0, 0.0, 1.0)
            val minChunkX = SectionPos.posToSectionCoord(footprint.minX)
            val maxChunkX = SectionPos.posToSectionCoord(footprint.maxX)
            val minChunkZ = SectionPos.posToSectionCoord(footprint.minZ)
            val maxChunkZ = SectionPos.posToSectionCoord(footprint.maxZ)
            for (chunkX in minChunkX..maxChunkX) {
                for (chunkZ in minChunkZ..maxChunkZ) {
                    if (world.chunkSource.getChunkNow(chunkX, chunkZ) == null) return
                }
            }
        }
        super.terrainCompact(positions)
    }

    override fun move(movementType: MoverType, movement: Vec3) {
        if (movementType != MoverType.SELF || !onGround() || isInWater || isWreck ||
            movement.horizontalDistanceSqr() < 1.0e-6 || Wheel.entries.none(::tireIsFlat)) {
            super.move(movementType, movement)
            return
        }
        val forward = Vec3.directionFromRotation(0f, getYaw(1f))
        val right = Vec3(forward.z, 0.0, -forward.x)
        val yawChange = radians(Mth.wrapDegrees(getYaw(1f) - getYaw(0f))).toDouble()
        val lateralSpeed = movement.dot(right)
        var lostGrip = 0.0
        var slide = 0.0
        for (wheel in Wheel.entries) {
            if (!tireIsFlat(wheel)) continue
            val loss = 1.0 - FLAT_TIRE_GRIP
            lostGrip += loss
            slide += (lateralSpeed - yawChange * wheel.z) * loss
        }
        val speed = movement.dot(forward)
        val previousSpeed = incomingVelocity.dot(forward)
        val braking = !(upInputDown || backInputDown)
        val longitudinal = if (braking) previousSpeed - speed else previousSpeed.coerceIn(-abs(speed), abs(speed)) - speed
        val adjusted = movement.add(right.scale((slide * .28).coerceIn(-.095, .095)))
            .add(forward.scale((longitudinal * lostGrip * .12).coerceIn(-.06, .06)))
        deltaMovement = adjusted
        super.move(movementType, adjusted)
    }

    private fun damageTiresOnImpact(movement: Vec3, clipped: Vec3) {
        if (level().isClientSide || isWreck || collisionCoolDown > 0) return
        if (horizontalCollision && clipped.horizontalDistanceSqr() > .22 * .22) {
            val impact = clipped.yRot(radians(getYaw(1f)))
            val compression = impact.horizontalDistance() - .22
            val damage = (compression * compression * 145.0).toFloat()
            val nearAxle = abs(impact.z) >= abs(impact.x) * .45
            val nearSide = abs(impact.x) >= abs(impact.z) * .45
            for (wheel in Wheel.entries) {
                if (nearAxle && wheel.front != (impact.z > 0.0)) continue
                if (nearSide && (wheel.x > 0.0) != (impact.x > 0.0)) continue
                damageTire(wheel, damage)
            }
        }
        if (verticalCollisionBelow && movement.y < -.60 && clipped.y < -.45) {
            val compression = -clipped.y - .45
            val damage = (compression * compression * 48.0).toFloat()
            for (wheel in Wheel.entries) damageTire(wheel, damage)
        }
    }

    override fun vMove(pType: MoverType, pPos: Vec3) {
        val before = position()
        super.vMove(pType, pPos)
        val clipped = pPos.subtract(position().subtract(before))
        if (horizontalCollision && clipped.horizontalDistanceSqr() < .035 * .035) {
            // Superb Warfare uses this flag to report an impact after resolving movement.
            horizontalCollision = false
            minorHorizontalCollision = false
        }
        if (pType == MoverType.SELF) damageTiresOnImpact(pPos, clipped)
    }

    override fun playStepSound(pos: BlockPos, state: BlockState) {
        // The FRV road loops replace the generic Superb Warfare wheel step.
    }

    override fun getDismountLocationForIndex(passenger: LivingEntity, index: Int): Vec3 {
        val preferred = computed().seats().getOrNull(index)?.dismountInfo?.position ?: return dismount(passenger)
        val yaw = radians(-getYaw(1f))
        val candidates = listOf(
            preferred, Vec3(-preferred.x, preferred.y, preferred.z),
            preferred.add(0.0, 0.0, .9), preferred.add(0.0, 0.0, -.9),
            Vec3(-preferred.x, preferred.y, preferred.z + .9), Vec3(-preferred.x, preferred.y, preferred.z - .9)
        ).map { position().add(it.yRot(yaw)) }
        val world = level()
        val feet = Mth.floor(y + .08)
        // Try both sides at road level before considering ground below the FRV.
        for (heightOffset in listOf(0, 1, -1)) for (candidate in candidates) {
            val origin = BlockPos.containing(candidate.x, feet + heightOffset.toDouble(), candidate.z)
            if (!world.hasChunkAt(origin)) continue
            val floor = world.getBlockFloorHeight(origin)
            if (!DismountHelper.isBlockFloorValid(floor)) continue
            val target = Vec3(candidate.x, origin.y + floor, candidate.z)
            if (target.y > y + 1.1 || target.y < y - 1.1) continue
            if (!world.getFluidState(BlockPos.containing(target)).isEmpty) continue
            for (pose in passenger.dismountPoses) {
                val bounds = passenger.getLocalBoundsForPose(pose).move(target)
                if (!world.worldBorder.isWithinBounds(bounds) || !DismountHelper.canDismountTo(world, target, passenger, pose)) continue
                passenger.pose = pose
                return target
            }
        }
        return dismount(passenger)
    }

    override fun baseTick() {
        for (wheel in Wheel.entries) {
            tireDrop[wheel.ordinal].update(if (tireIsFlat(wheel)) FLAT_TIRE_DROP else 0f, FLAT_TIRE_DROP)
        }
        incomingVelocity = deltaMovement
        tickSteering()
        super.baseTick()
        tickWindowSeats()
        (getNthEntity(0) as? Player)?.let { driver ->
            if (driver.isUsingItem) driver.stopUsingItem()
        }
        if (level().isClientSide) {
            tickSuspension()
            tickWheelSpin()
            previousGunAngles = currentGunAngles
            currentGunAngles = Vec2(entityData.get(GUN_YAW), entityData.get(GUN_PITCH))
            previousGunRecoil = currentGunRecoil
            currentGunRecoil = Vec2(entityData.get(GUN_RECOIL_YAW), entityData.get(GUN_RECOIL_PITCH))
            return
        }
        if (tickCount == 1 || tickCount % 5 == 0) {
            val ambient = level().getMaxLocalRawBrightness(BlockPos.containing(x, y + 1.5, z))
            val threshold = if (lightsOn) LIGHTS_OFF_AT else LIGHTS_ON_BELOW
            entityData.set(LIGHTS_ON, !isWreck && ambient < threshold)
        }
        if (!isWreck && getNthEntity(0) != null && decoyInputDown) horn()
        (level() as? ServerLevel)?.let(::tickGun)
    }
}
