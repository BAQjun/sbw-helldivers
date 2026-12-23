package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.*
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import net.minecraft.core.particles.ParticleTypes
import kotlin.math.PI

import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.tags.DamageTypeTags
import com.atsuishio.superbwarfare.init.ModDamageTypes
import com.atsuishio.superbwarfare.tools.OBB

class PatriotRocketEntity(type: EntityType<out com.atsuishio.superbwarfare.entity.projectile.SmallRocketEntity>, level: Level) :
    SentryRocketEntity(type, level) {
    override val innerBlastRadius get() = 1.0
    init {
        setDamage(200f)
        setExplosionDamage(64f)
        setExplosionRadius(2f)
    }
}

class PatriotEntity(type: EntityType<*>, level: Level) : VehicleEntity(type, level) {
    companion object {
        private fun intField() = SynchedEntityData.defineId(PatriotEntity::class.java, EntityDataSerializers.INT)
        private val ROCKETS = intField()
        private val AMMO = intField()
        private const val FIRST_RECOIL = 114
        private const val START_SOUND: Byte = 118
        private const val STOP_SOUND: Byte = 119
        private const val BOARD_TICKS = 40
        private val CANNON_LAYERS = arrayOf("emancipator_report", "emancipator_kick", "emancipator_mech", "emancipator_supersonic", "emancipator_transient_close")
        private val SPIN = intField()
        private val PITCH = intField()
        private val STOMP = intField()
        private val SEAT_CHANGE = intField()
        // Same order as the four limb boxes in patriot.json.
        private val LIMBS = Array(4) { SynchedEntityData.defineId(PatriotEntity::class.java, EntityDataSerializers.FLOAT) }
        private val KEYS = arrayOf("LauncherHP","GunHP","LeftLegHP","RightLegHP")
    }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        super.defineSynchedData(builder)
        builder.define(ROCKETS,leftCapacity)
        builder.define(AMMO,rightCapacity)
        builder.define(SPIN,0)
        builder.define(PITCH,0)
        builder.define(STOMP,0)
        builder.define(SEAT_CHANGE,0)
        for (i in LIMBS.indices) builder.define(LIMBS[i], if (i < 2) 120f else 90f)
    }

    val emancipator get() = type === ModEntities.EMANCIPATOR.get()
    val leftCapacity get() = if (emancipator) 100 else 14
    val rightCapacity get() = if (emancipator) 100 else 1350
    val rockets get() = entityData.get(ROCKETS)
    val rounds get() = entityData.get(AMMO)
    fun limb(i: Int) = entityData.get(LIMBS[i])
    private var struck: Int? = null
    private var trigger: Player? = null
    private var expiry = 0L
    private var launch = false
    private var fire = false
    private var cooldown = 0
    private var lastElevation = 0f
    private var traverseTicks = 0
    private var oldPitch = 0f
    private var spinAngle = 0f
    private var spinStep = 0f
    val gait = PatriotGait()
    internal val seatMotion = WalkerSeat()

    internal val operational get() = !isWreck && entityData.get(SEAT_CHANGE) == WalkerSeat.READY
    internal var seatSoundSequence = 0
        private set

    override fun canAddPassenger(passenger: Entity): Boolean {
        if (!super.canAddPassenger(passenger) || isWreck || passenger !is Player) return false
        return isAtRearHatch(passenger)
    }

    fun isAtRearHatch(passenger: Player): Boolean {
        // A narrow rear cone clipped to the width of the hatch, in hull coordinates.
        val local = passenger.position().subtract(position()).yRot(yRot * Mth.DEG_TO_RAD)
        val lateral = kotlin.math.abs(local.x)
        return local.z < 0.0 && lateral <= 1.0 && lateral <= -local.z * .577350269
    }

    private fun updateSeat() {
        val stamp = entityData.get(SEAT_CHANGE)
        val server = level() as? ServerLevel
        if (server == null) {
            seatMotion.tick(stamp, level().gameTime)
            return
        }
        val occupied = !isWreck && getNthEntity(0) is Player
        if (occupied != (stamp > 0)) {
            val now = server.gameTime.toInt().coerceAtLeast(1)
            entityData.set(SEAT_CHANGE, if (occupied) now else -now)
            if (!isWreck) server.broadcastEntityEvent(this, if (occupied) START_SOUND else STOP_SOUND)
        } else if (occupied && stamp != WalkerSeat.READY && server.gameTime - stamp >= BOARD_TICKS) {
            entityData.set(SEAT_CHANGE, WalkerSeat.READY)
        }
    }
    private var stomper: Player? = null
    val stompAge: Int get() {
        val start = entityData.get(STOMP)
        return if (start == 0) -1 else (level().gameTime.toInt() - start).coerceAtLeast(0)
    }
    fun rotor(t: Float) = spinAngle + t * spinStep
    fun pitchAt(t: Float) = Mth.lerp(t, oldPitch, entityData.get(PITCH) / 100f)

    override fun hidePassenger(index: Int) = true
    override fun supportEntities() = Unit

    override fun getCameraRotation(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): net.minecraft.world.phys.Vec2? =
        if ((isFirstPerson || rearCamera()) && !isWreck) net.minecraft.world.phys.Vec2(player.getViewYRot(partialTicks), player.getViewXRot(partialTicks))
        else super.getCameraRotation(partialTicks, player, zoom, isFirstPerson)

    private fun rearCamera() = net.minecraft.client.Minecraft.getInstance().options.cameraType ==
        net.minecraft.client.CameraType.THIRD_PERSON_BACK

    private fun clearPath(start: Vec3, offset: Vec3): Vec3 {
        val hit = level().clip(net.minecraft.world.level.ClipContext(start, start.add(offset),
            net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE, this))
        if (hit.type == net.minecraft.world.phys.HitResult.Type.MISS) return start.add(offset)
        return start.add(offset.normalize().scale((start.distanceTo(hit.location)-.22).coerceAtLeast(0.0)))
    }

    private fun shoulder(t: Float, yaw: Float): Vec3 {
        val pivot = point(t,0.0,3.68,-.43)
        val right = Vec3.directionFromRotation(0f,yaw+90f)
        return clearPath(pivot,right.scale(2.1))
    }

    private fun cockpit(t: Float) = point(t, 0.0, 3.27 + gait.sample(0,t), .28)
    private enum class Arm(val speed: Float, val offset: Vec3) {
        ROCKET(5f, Vec3(1.38, 0.0, 1.13)),
        GUN(14f, Vec3(-1.38, -.53, 1.9)),
        LEFT_TOP(7.5f, Vec3(1.71, -.547, 2.0)),
        LEFT_BOTTOM(7.5f, Vec3(1.71, -.900, 2.0)),
        RIGHT_TOP(7.5f, Vec3(-1.71, -.561, 2.0)),
        RIGHT_BOTTOM(7.5f, Vec3(-1.71, -.914, 2.0))
    }

    private fun weapon(left: Boolean): Arm {
        if (!emancipator) return if (left) Arm.ROCKET else Arm.GUN
        return if (left) {
            if (rockets % 2 == 0) Arm.LEFT_TOP else Arm.LEFT_BOTTOM
        } else if (rounds % 2 == 0) Arm.RIGHT_TOP else Arm.RIGHT_BOTTOM
    }

    // 175 RPM = 48/7 ticks per shot. Carry the remainder only while held.
    private val cannonDelay = IntArray(2)
    private val recoilStart = IntArray(4) { -100 }

    override fun handleEntityEvent(id: Byte) {
        if (id == START_SOUND || id == STOP_SOUND) {
            if (level().isClientSide) {
                seatSoundSequence++
                com.example.sbwhelldiver.client.PatriotServo.seatSound(this, id == START_SOUND)
            }
            return
        }
        val barrel = id.toInt() - FIRST_RECOIL
        if (emancipator && barrel in recoilStart.indices) recoilStart[barrel] = tickCount
        else super.handleEntityEvent(id)
    }

    fun barrelTravel(barrel: Int, partial: Float): Double {
        val age = tickCount - recoilStart[barrel] + partial.toDouble()
        if (age !in 0.0..5.0) return 0.0
        // Fast kick, then a damped return along the local bore axis.
        if (age < 1.0) return .16 * age * (2.0 - age)
        val t = (age - 1.0) / 4.0
        return .16 * (1.0 - t*t*(3.0 - 2.0*t))
    }

    private fun fireCannons(server: ServerLevel, player: Player?) {
        var target: Vec3? = null
        for (side in 0..1) {
            val left = side == 0
            val remaining = if (left) rockets else rounds
            if (cannonDelay[side] > 0) cannonDelay[side] -= 7
            if (player == null || !(if (left) launch else fire) || remaining <= 0 || limb(side) <= 0) {
                cannonDelay[side] = maxOf(0, cannonDelay[side])
                continue
            }
            if (cannonDelay[side] > 0) continue
            val shell = ModEntities.EMANCIPATOR_SHELL.get().create(server) ?: continue
            val arm = weapon(left)
            val (tip, d) = shot(arm, 1f, target ?: zero(1f, shoulderAim).also { target = it })
            shell.owner = player
            shell.setPos(tip.x, tip.y, tip.z)
            shell.setCustomGravity(.01f)
            shell.shoot(d.x, d.y, d.z, arm.speed, 0f)
            if (!server.addFreshEntity(shell)) continue
            server.broadcastEntityEvent(this, (FIRST_RECOIL + side * 2 + remaining % 2).toByte())
            cannonDelay[side] = 48 + cannonDelay[side]
            entityData.set(if (left) ROCKETS else AMMO, remaining - 1)
            for (layer in CANNON_LAYERS) sound(server, tip, layer, .31f)
            server.sendParticles(ParticleTypes.FLAME, tip.x, tip.y, tip.z, 5, .045, .045, .045, .05)
        }
    }

    private data class Shot(val tip: Vec3, val direction: Vec3, val zero: Vec3, val flightTicks: Double)

    // Aim from the stable cockpit axis, independent of client-only walking bob.
    private fun zero(t: Float, rear: Boolean): Vec3 {
        val start = if (rear) shoulder(t,getYaw(t)) else point(t, 0.0, 3.27, .28)
        val axis = Vec3.directionFromRotation(pitchAt(t), getYaw(t)).normalize()
        // A miss stays at the trace limit. A short fallback crosses the two
        // bore lines in front of distant targets and reverses their parallax.
        val target = EmplacementAimTrace.trace(this, start, axis, 220.0)
        return if (start.distanceToSqr(target) < 9.0) start.add(axis.scale(3.0)) else target
    }

    private fun shot(arm: Arm, t: Float, target: Vec3): Shot {
        val v = arm.offset.xRot(-pitchAt(t)*Mth.DEG_TO_RAD)
        val tip = point(t,v.x,v.y+3.28+gait.stompBob(t),v.z-.43+gait.lean(t))
        val delta = target.subtract(tip)
        var corrected = delta
        // Both projectiles move first, then lose vertical speed once per tick.
        repeat(4) {
            val ticks = corrected.length() / arm.speed
            val whole = kotlin.math.floor(ticks)
            val drop = .01f.toDouble() * whole * (ticks - (whole + 1.0) * .5)
            corrected = delta.add(0.0,drop,0.0)
        }
        return Shot(tip,corrected.normalize(),target,corrected.length() / arm.speed)
    }

    fun reticlePoint(t: Float, rocketRequested: Boolean): Vec3 {
        val rocket = rockets > 0 && limb(0) > 0
        val arm = weapon(rocket && (rocketRequested || rounds == 0 || limb(1) <= 0))
        val shot = shot(arm,t,zero(t,rearCamera()))
        var pos = shot.tip
        var velocity = shot.direction.scale(arm.speed.toDouble())
        // Stop at the zero point, including a partial final tick. Only a real
        // obstruction between the muzzle and that point can move the ring.
        repeat(kotlin.math.ceil(shot.flightTicks).toInt()) { tick ->
            val step = velocity.scale(minOf(1.0, shot.flightTicks - tick))
            val end = pos.add(step)
            val hit = EmplacementAimTrace.trace(this,pos,step,step.length())
            if (hit.distanceToSqr(end) > 1e-10) return hit
            pos = end
            velocity = velocity.add(0.0,-.01f.toDouble(),0.0)
        }
        return shot.zero
    }

    override fun getCameraPosition(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): Vec3? =
        when {
            isFirstPerson -> cockpit(partialTicks)
            rearCamera() && !isWreck -> {
                val yaw = player.getViewYRot(partialTicks)
                val look = Vec3.directionFromRotation(player.getViewXRot(partialTicks),yaw)
                clearPath(shoulder(partialTicks,yaw),look.scale(-4.95))
            }
            else -> super.getCameraPosition(partialTicks,player,zoom,false)
        }

    override fun travel() {
        val driver = getNthEntity(0) as? Player
        if (driver == null || !operational) {
            deltaMovement = deltaMovement.multiply(.6,1.0,.6)
            return
        }
        yRot += Mth.wrapDegrees(driver.yRot - yRot).coerceIn(-5f,5f)
        if (!level().isClientSide) entityData.set(PITCH,(driver.xRot.coerceIn(-45f,45f)*100).toInt())
        if (stompAge in 0..24) {
            deltaMovement = Vec3(0.0,deltaMovement.y,0.0)
            return
        }
        val x = leftInputDown.compareTo(rightInputDown).toDouble()
        val z = forwardInputDown.compareTo(backInputDown).toDouble()
        val target = WalkerMotion.target(x,z).yRot(-yRot*Mth.DEG_TO_RAD)
        // LocomotionComponentData acceleration/deceleration, converted to blocks/tick虏.
        val current = deltaMovement.multiply(1.0,0.0,1.0)
        val limit = if (target.dot(current) < current.lengthSqr()) 30.0/400 else 10.0/400
        val change = target.subtract(current)
        val velocity = if (change.lengthSqr() <= limit*limit) target
            else current.add(change.normalize().scale(limit))
        deltaMovement = Vec3(velocity.x,deltaMovement.y,velocity.z)
    }

    override fun updateOBB() {
        super.updateOBB()
        for (i in 0..1) if (limb(i) <= 0f)
            obb.getOrNull(i)?.getOBB()?.setExtents(Vector3d())
    }

    // SBW normally processes passenger damage before it dismounts the crew.
    override fun destroy() {
        if (level() !is ServerLevel || destructionStarted) return
        destructionStarted = true
        isWreck = true
        val pilot = getNthEntity(0) as? net.minecraft.server.level.ServerPlayer
        if (pilot != null && pilot.isAlive) ejectPilot(pilot)
        super.destroy()
    }

    private var destructionStarted = false

    private fun ejectPilot(pilot: net.minecraft.server.level.ServerPlayer) {
        val world = level()
        val hatch = position().add(0.0,2.0,0.0)
        val back = Vec3.directionFromRotation(0f,yRot+180f)
        val side = Vec3.directionFromRotation(0f,yRot+90f)
        pilot.stopRiding()
        // Prefer the rear hatch, then either rear quarter. Leave the normal
        // dismount untouched if every route is blocked.
        for (distance in doubleArrayOf(3.5,2.65,2.2)) {
            for (offset in doubleArrayOf(0.0,-1.2,1.2)) {
                for (rise in doubleArrayOf(0.0,.6,-.75)) {
                    val exit = hatch.add(back.scale(distance)).add(side.scale(offset)).add(0.0,rise,0.0)
                    val box = pilot.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(exit)
                    if (!world.worldBorder.isWithinBounds(box) || !world.noCollision(pilot,box)) continue
                    if (world.clip(net.minecraft.world.level.ClipContext(hatch,exit,
                            net.minecraft.world.level.ClipContext.Block.COLLIDER,
                            net.minecraft.world.level.ClipContext.Fluid.NONE,this)).type !=
                        net.minecraft.world.phys.HitResult.Type.MISS) continue
                    pilot.teleportTo(exit.x,exit.y,exit.z)
                    pilot.deltaMovement = back.scale(.42).add(0.0,.23,0.0)
                    pilot.hurtMarked = true
                    pilot.fallDistance = 0f
                    return
                }
            }
        }
    }

    private var lastGasTick = Long.MIN_VALUE
    private var gasTicks = 0

    // One exposure clock per chassis, even where different gas sources overlap.
    fun exposeToGas() {
        val server = level() as? ServerLevel ?: return
        val now = server.gameTime
        if (isWreck || !isAlive || health <= 0f || lastGasTick == now) return
        if (lastGasTick != now - 1) gasTicks = 0
        lastGasTick = now
        if (++gasTicks < com.example.sbwhelldiver.effect.GasEffect.INTERVAL) return
        gasTicks = 0
        super.onHurt(com.example.sbwhelldiver.effect.GasEffect.DAMAGE, null, true)
        if (health <= 0f && !isWreck && !isRemoved) destroy()
    }

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        if (source.`is`(DamageTypeTags.IS_FIRE)) return false
        val prev = struck
        struck = if (level().isClientSide || isWreck) null else aimedLimb(source)
        val i = struck
        val before = i?.let(::limb)
        return try {
            super.hurt(source,amount) || (i != null && before != null && limb(i) < before)
        } finally {
            struck = prev
        }
    }

    override fun onHurt(amount: Float, attacker: Entity?, send: Boolean) {
        val i = struck
        if (i == null || !send || amount <= 0 || !amount.isFinite()) {
            super.onHurt(amount,attacker,send)
            return
        }
        val remaining = (limb(i)-amount).coerceAtLeast(0f)
        entityData.set(LIMBS[i],remaining)
        if (i >= 2) {
            super.onHurt(amount,attacker,true)
            if (remaining == 0f && health > 0f && !isWreck) {
                health = 0f
                destroy()
            }
        }
    }

    private var shoulderAim = false
    private var releaseMountButton = false

    override fun addPassenger(passenger: Entity) {
        super.addPassenger(passenger)
        if (level().isClientSide || passenger !is Player) return
        // A same-tick pilot change must start a fresh boarding cycle.
        entityData.set(SEAT_CHANGE, 0)
        releaseMountButton = true
        trigger = null
        launch = false
        fire = false
    }

    fun controls(player: Player, primary: Boolean, secondary: Boolean, rear: Boolean, stomp: Boolean) {
        if (player !== getNthEntity(0) || !player.isAlive || player.isSpectator || isWreck) return
        if (!secondary) releaseMountButton = false
        if (!operational) return
        if (stomp && stompAge < 0 && onGround() && limb(2)>0 && limb(3)>0) {
            stomper = player
            entityData.set(STOMP,level().gameTime.toInt().let { if (it == 0) 1 else it })
        }
        shoulderAim = rear
        trigger = player
        expiry = level().gameTime + 4
        launch = primary
        fire = !releaseMountButton && secondary
    }

    override fun baseTick() {
        oldPitch = entityData.get(PITCH)/100f
        super.baseTick()
        if (!level().isClientSide && stomper != null &&
            (stompAge >= 34 || isWreck || stomper !== getNthEntity(0) || stomper?.isAlive != true)) {
            stomper = null
            entityData.set(STOMP,0)
        }
        updateSeat()
        gait.tick(this)
        if (level().isClientSide) {
            spinAngle = (spinAngle + spinStep) % 360f
            spinStep = entityData.get(SPIN)*6f
            return
        }
        val server = level() as? ServerLevel ?: return
        val pilot = getNthEntity(0) as? Player
        if (pilot != null) pilot.removeEffect(com.example.sbwhelldiver.init.ModEffects.GAS)
        val player = trigger?.takeIf { operational && it === getNthEntity(0) && it.isAlive && !it.isSpectator && server.gameTime <= expiry && !isWreck }
        if (player == null) trigger = null
        cooldown = if (cooldown > 0) cooldown-3 else 0
        val pitch = entityData.get(PITCH)/100f
        if (player != null && kotlin.math.abs(pitch-lastElevation) >= .35f && (limb(0)>0 || limb(1)>0)) {
            if (traverseTicks == 0) sound(server,position(),"patriot_servo_start",.25f)
            traverseTicks = 2
        } else if (traverseTicks > 0 && --traverseTicks == 0) {
            sound(server,position(),"patriot_servo_stop",.22f)
        }
        lastElevation = pitch
        if (emancipator) return fireCannons(server, player)
        val before = entityData.get(SPIN)
        val spinning = fire && player != null && rounds > 0 && limb(1)>0
        val spin = (before + if (spinning) 1 else -1).coerceIn(0,20)
        entityData.set(SPIN,spin)
        if (spinning && spin < 20) {
            if (before == 0) sound(server,position(),"patriot_up",.35f)
            sound(server,position(),"patriot_spin",.14f)
        }
        if (spin == 19 && before == 20) sound(server,position(),"patriot_down",.4f)
        if (player == null) return
        val rocketReady = launch && rockets > 0 && limb(0)>0 && cooldown<=0
        val gunReady = spin == 20 && spinning
        if (!rocketReady && !gunReady) return
        val target = zero(1f,shoulderAim)
        if (rocketReady) {
            val shell = ModEntities.PATRIOT_ROCKET.get().create(server) ?: return
            val (tip,d) = shot(Arm.ROCKET,1f,target)
            shell.owner = player
            shell.setPos(tip)
            shell.setCustomGravity(.01f)
            shell.shoot(d.x,d.y,d.z,Arm.ROCKET.speed,0f)
            if (server.addFreshEntity(shell)) {
                entityData.set(ROCKETS,rockets-1)
                cooldown += 40
                for (i in 1..4) sound(server,tip,"patriot_rocket$i",.45f)
                server.sendParticles(ParticleTypes.FLAME,tip.x,tip.y,tip.z,9,.09,.09,.09,.07)
            }
        }
        if (gunReady) {
            val bullet = ModEntities.SENTRY_BULLET.get().create(server) as? SentryBulletEntity ?: return
            val (tip,d) = shot(Arm.GUN,1f,target)
            bullet.owner = player
            bullet.emitterId = id
            bullet.setPos(tip)
            bullet.setDamage(15f)
            bullet.setCustomGravity(.01f)
            bullet.shoot(d.x,d.y,d.z,Arm.GUN.speed,0f)
            if (server.addFreshEntity(bullet)) {
                entityData.set(AMMO,rounds-1)
                // Keep multi-second reports separate from the 20 Hz mechanical layers.
                if (before < 20) {
                    sound(server,tip,"patriot_report",.38f)
                    sound(server,tip,"patriot_tail",.30f)
                }
                for (i in 1..4) sound(server,tip,"patriot_gun$i",.22f)
                server.sendParticles(ParticleTypes.FLAME,tip.x,tip.y,tip.z,2,.04,.04,.04,.04)
            }
        }
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        super.addAdditionalSaveData(tag)
        tag.putInt("PatriotRounds",rounds)
        tag.putInt("PatriotRockets",rockets)
        for (i in KEYS.indices) tag.putFloat(KEYS[i],limb(i))
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        super.readAdditionalSaveData(tag)
        if (tag.contains("PatriotRounds")) entityData.set(AMMO,tag.getInt("PatriotRounds").coerceIn(0,rightCapacity))
        if (tag.contains("PatriotRockets")) entityData.set(ROCKETS,tag.getInt("PatriotRockets").coerceIn(0,leftCapacity))
        for (i in KEYS.indices) if (tag.contains(KEYS[i])) entityData.set(LIMBS[i],tag.getFloat(KEYS[i]).coerceIn(0f,if(i<2)120f else 90f))
    }
    override fun hasEnergyStorage() = false
    override val maxEnergy: Int get() = 0
    override var energy: Int
        get() = Int.MAX_VALUE
        set(_) {}
    override fun consumeEnergy(amount: Int) {}

    private fun sound(server: ServerLevel, tip: Vec3, key: String, volume: Float = 1f) {
        ModSounds.EVENTS[key]?.let { server.playSound(null,tip.x,tip.y,tip.z,it.get(),SoundSource.NEUTRAL,volume,1f) }
    }

    private fun point(t: Float, x: Double, y: Double, z: Double): Vec3 {
        val v = getVehicleTransform(t).transformPosition(Vector3d(x,y,z))
        return Vec3(v.x,v.y,v.z)
    }

    private fun aimedLimb(source: DamageSource): Int? {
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
                end = start.add(direct.getViewVector(1f).scale(direct.entityInteractionRange()))
            }
            else -> return null
        }
        val from = Vector3d(start.x, start.y, start.z)
        val to = Vector3d(end.x, end.y, end.z)
        var distance = Double.POSITIVE_INFINITY
        var part: Int? = null
        for ((index,info) in obb.withIndex()) {
            if (index < 4 && limb(index) <= 0) continue
            if (info.part == OBB.Part.COLLISION) continue
            val box = info.getOBB()
            val hit = if (box.contains(start)) from else box.clip(from, to).orElse(null) ?: continue
            val depth = hit.distanceSquared(from)
            if (depth >= distance) continue
            distance = depth
            part = index.takeIf { it < 4 }
        }
        return part
    }
}
