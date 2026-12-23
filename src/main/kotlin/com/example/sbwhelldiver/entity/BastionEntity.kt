package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.atsuishio.superbwarfare.tools.ParticleTool
import com.atsuishio.superbwarfare.data.vehicle.subdata.EngineInfo
import com.example.sbwhelldiver.client.BastionCameraShake
import com.example.sbwhelldiver.compat.TaczShieldAim
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModSounds
import net.minecraftforge.fml.ModList
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.*
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec2
import net.minecraft.world.entity.MoverType
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.level.ClipContext
import net.minecraft.server.level.ServerPlayer
import kotlin.math.PI

class BastionShellEntity(type: EntityType<out com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>, level: Level) :
    SentryCannonShellEntity(type, level) {
    override val innerBlastRadius get() = 3.3
    init {
        setDamage(560f)
        setExplosionDamage(120f)
        setExplosionRadius(10f)
    }
}

class BastionEntity(type: EntityType<*>, level: Level, val storm: Boolean = false) : VehicleEntity(type, level) {
    override fun hurt(source: net.minecraft.world.damagesource.DamageSource, amount: Float): Boolean {
        val damage = ArmorRules.vehicle(this, source, 4, amount)
        return damage > 0f && super.hurt(source, damage)
    }

    private var destructionStarted = false

    override fun destroy() {
        if (level() !is ServerLevel || destructionStarted) return
        destructionStarted = true
        isWreck = true
        // Dismount before SBW applies destruction damage to occupied seats.
        passengers.filterIsInstance<ServerPlayer>().filter { it.isAlive }.forEachIndexed { index, player ->
            CrewProtection.eject(this, player, index)
        }
        super.destroy()
    }

    companion object {
        private fun <T> field(serializer: EntityDataSerializer<T>) =
            SynchedEntityData.defineId(BastionEntity::class.java, serializer)
        private val ROTOR_PHASE = field(EntityDataSerializers.INT)
        private val SPIN = field(EntityDataSerializers.INT)
        private val SMOKES = field(EntityDataSerializers.INT)
        private val MISSILES = field(EntityDataSerializers.INT)
        private val BELTS = field(EntityDataSerializers.INT)
        private val BELT = field(EntityDataSerializers.INT)
        private val SELECTOR = field(EntityDataSerializers.INT)
        private val GEAR = field(EntityDataSerializers.INT)
        private val DRIVE_RATIO = field(EntityDataSerializers.FLOAT)
        private val YAW = field(EntityDataSerializers.FLOAT)
        private val PITCH = field(EntityDataSerializers.FLOAT)
        private const val RELOAD_TICKS = 100
        private val RELOAD_END = field(EntityDataSerializers.LONG)
        private val CANNON_FIRED_AT = field(EntityDataSerializers.LONG)
        private val LOADED = field(EntityDataSerializers.BOOLEAN)
        private val RESERVE = field(EntityDataSerializers.INT)
        private val AMMO = field(EntityDataSerializers.INT)
        private val HATCH = field(EntityDataSerializers.INT)
        private val FUEL = field(EntityDataSerializers.FLOAT)

        private const val TRAVERSE_DEG_PER_SECOND = 35f
        private const val ELEVATION_DEG_PER_SECOND = 25f
        const val ROTOR_X = .242674
        const val ROTOR_Y = -.04549
        // Offset from the rotor axis to the bore at twelve o'clock, in gun-local metres.
        private const val BORE_RADIUS = .119
        const val PIVOT_Z = -1.95887
        const val PIVOT_Y = 2.49891
    }

    override fun defineSynchedData() {
        super.defineSynchedData()
        entityData.define(SELECTOR, 2)
        entityData.define(GEAR, 2)
        entityData.define(DRIVE_RATIO, 0f)
        entityData.define(YAW, 0f)
        entityData.define(PITCH, 0f)
        entityData.define(CANNON_FIRED_AT, Long.MIN_VALUE)
        entityData.define(LOADED, true)
        entityData.define(RELOAD_END, 0L)
        entityData.define(RESERVE, 30)
        entityData.define(AMMO, 2000)
        entityData.define(HATCH, 0)
        entityData.define(ROTOR_PHASE, 0)
        entityData.define(SPIN, 0)
        entityData.define(SMOKES, 20)
        entityData.define(MISSILES, 20)
        entityData.define(BELTS, 6)
        entityData.define(BELT, 300)
        entityData.define(FUEL, 60f)
    }

    internal val drive = VehicleDrive(this,SELECTOR,GEAR,DRIVE_RATIO,FUEL,VehicleDrive.Spec.TANK,30000f)
    val rpm get() = drive.rpm

    val loaded get() = entityData.get(LOADED)
    val reserve get() = entityData.get(RESERVE)
    val rounds get() = entityData.get(AMMO)
    val liters get() = entityData.get(FUEL)

    private val armament = if (storm) StormArmament(SiloMissileEntity::finishStormGuide) else null
    internal fun guiding(rocket: SiloMissileEntity) = armament?.active === rocket && !isWreck &&
        firingPlayer?.vehicle === this && getNthEntity(1) === firingPlayer && level().gameTime <= expires
    val belt get() = entityData.get(BELT)
    val belts get() = entityData.get(BELTS)
    val missiles get() = entityData.get(MISSILES)
    val smokes get() = entityData.get(SMOKES)
    val rotationSpeed get() = entityData.get(SPIN) / StormArmament.WIND.toFloat()
    private var previousRotation = 0f
    private var rotation = 0f
    fun rotorAngle(t: Float) = Mth.rotLerp(t, previousRotation, rotation)
    val beltReloading get() = entityData.get(RELOAD_END) > level().gameTime
    fun beltFill(t: Float) = if (!beltReloading) belt / 300f else
        (1f - (entityData.get(RELOAD_END) - level().gameTime - t) / StormArmament.RELOAD).coerceIn(0f, 1f)
    private var tailDelay = 0

    private fun syncStorm(state: StormArmament<SiloMissileEntity>) {
        entityData.set(BELT, state.rounds)
        entityData.set(BELTS, state.belts)
        entityData.set(MISSILES, state.missiles)
        entityData.set(SMOKES, state.smoke)
        entityData.set(SPIN, state.spin)
        entityData.set(ROTOR_PHASE, state.phase)
        entityData.set(RELOAD_END, if (state.reload > 0) level().gameTime + state.reload else 0L)
    }

    private fun mountingPoint(t: Float, x: Double, y: Double, z: Double): Vec3 {
        val v = Vector3d(x,y,z).rotateX(Math.toRadians(elevation(t).toDouble()))
            .rotateY(Math.toRadians(-traverse(t).toDouble()))
        return point(t, v.x, PIVOT_Y + v.y, PIVOT_Z + v.z)
    }

    fun designator(t: Float) = mountingPoint(t, 0.0, .351, 1.248)
    private fun stormAim(gunner: ServerPlayer) =
        SiloMissileEntity.aimPoint(gunner, designator(1f), bore(1f), this)

    private fun smokeScreen(server: ServerLevel) {
        val state = armament ?: return
        if (!state.dispenseSmoke()) return
        syncStorm(state)
        for (side in intArrayOf(-1, 1)) for (front in intArrayOf(-1, 1)) {
            val origin = point(1f, side * (if (front > 0) 1.98 else 2.44), 3.24, if (front > 0) -1.23 else -3.91)
            val target = point(1f, side * 4.2, .8, front * 4.2)
            val hit = server.clip(ClipContext(origin, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
            MortarFieldEntity.create(server, hit.location, MortarFieldEntity.Kind.SMOKE, 7.0)
            server.sendParticles(ParticleTypes.POOF, origin.x, origin.y, origin.z, 12, .24, .15, .24, .16)
        }
        for (i in 1..4) sound(server,position(),"storm_smoke$i",.55f)
    }

    private fun launch(server: ServerLevel, player: ServerPlayer, slot: Int): SiloMissileEntity? {
        val side = if (slot % 2 == 0) -1 else 1
        val column = if (slot < 10) slot / 2 else 9 - slot / 2
        val start = point(1f, side * 1.422 + .01185 - .28912 * (column - 2), 3.24,
            -4.511 - if (slot < 10) .61423 else .30741)
        val rocket = ModEntities.SILO_MISSILE.get().create(server) ?: return null
        rocket.configureStorm(player, start, stormAim(player), id)
        if (!server.addFreshEntity(rocket)) return null
        entityData.set(CANNON_FIRED_AT, server.gameTime)
        for (i in 1..4) sound(server,start,"storm_launch$i",.7f)
        server.sendParticles(ParticleTypes.FLASH,start.x,start.y+.2,start.z,1,.0,.0,.0,.0)
        server.sendParticles(ParticleTypes.FLAME,start.x,start.y+.1,start.z,26,.14,.24,.14,.12)
        server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,start.x,start.y,start.z,14,.26,.12,.26,.045)
        return rocket
    }

    private fun requestBelt(server: ServerLevel, state: StormArmament<SiloMissileEntity>) {
        if (state.reloadBelt()) {
            syncStorm(state)
            sound(server, designator(1f), "storm_reload", .55f)
        }
    }

    private fun tickStorm(server: ServerLevel, state: StormArmament<SiloMissileEntity>) {
        val player = (getNthEntity(1) as? ServerPlayer)?.takeIf {
            it === firingPlayer && it.isAlive && !it.isSpectator && !isWreck && server.gameTime <= expires
        }
        if (player == null) {
            state.release()
            firingPlayer = null
        } else {
            state.active?.let {
                if (it.isRemoved) it.finishStormGuide()
                else it.guideStorm(id, stormAim(player))
            }
        }
        if (tailDelay > 0) tailDelay--
        val spinning = state.spin
        state.tick(player != null && cannon) { index ->
            val shot = ModEntities.SENTRY_BULLET.get().create(server) as? SentryBulletEntity ?: return@tick false
            val side = if (index % 2 == 0) -1 else 1
            val tip = stormMuzzle(1f, side)
            val d = bore(1f)
            shot.owner = player
            shot.emitterId = id
            shot.setPos(tip)
            shot.setDamage(20f)
            shot.setCustomGravity(.01f)
            shot.shoot(d.x,d.y,d.z,14f,0f)
            if (!server.addFreshEntity(shot)) return@tick false
            server.sendParticles(ParticleTypes.FLAME,tip.x,tip.y,tip.z,2,.04,.04,.04,.04)
            for (i in 1..3) sound(server,tip,"storm_gun$i",.3f)
            if (tailDelay == 0) {
                sound(server,tip,"storm_tail",.22f)
                tailDelay = 60
            }
            true
        }
        if (spinning == 0 && state.spin > 0) sound(server,designator(1f),"storm_up",.55f)
        if (state.spin < spinning && spinning == StormArmament.WIND) sound(server,designator(1f),"storm_down",.45f)
        if (state.rounds == 0 && state.reload == 0 && !isWreck) requestBelt(server,state)
        syncStorm(state)
    }

    private var engineRunning = false
    private var reload = 0

    private fun startReload(ticks: Int) {
        reload = if (!loaded && reserve > 0) ticks.coerceIn(1, RELOAD_TICKS) else 0
        entityData.set(RELOAD_END, if (reload > 0) level().gameTime + reload else 0L)
    }

    fun reloadFraction(partial: Float): Float {
        if (loaded) return 1f
        val end = entityData.get(RELOAD_END)
        if (reserve == 0 || end == 0L) return 0f
        return (1f - ((end - level().gameTime).toFloat() - partial) / RELOAD_TICKS).coerceIn(0f, 1f)
    }

    private var burstDelay = 0
    private var firingPlayer: Player? = null
    private var expires = 0L
    private var cannon = false
    private var coax = false
    private var oldYaw = 0f
    private var oldPitch = 0f
    private var currentYaw = 0f
    private var currentPitch = 0f
    private val occupants = arrayOfNulls<Player>(2)
    private val lift = FloatArray(2)
    private val lastLift = FloatArray(2)
    private var previousTrackPos: Vec3? = null
    private var previousTrackYaw = 0f
    var lightsOn = false
        private set
    val wheelAngle = FloatArray(2)
    val lastWheelAngle = FloatArray(2)
    fun traverse(t: Float) = if (level().isClientSide) Mth.lerp(t, oldYaw, currentYaw) else entityData.get(YAW)
    fun elevation(t: Float) = if (level().isClientSide) Mth.lerp(t, oldPitch, currentPitch) else entityData.get(PITCH)
    fun opening(i: Int, t: Float) = Mth.lerp(t, lastLift[i], lift[i])
    override fun hasEnergyStorage() = false
    override val maxEnergy: Int get() = 0
    override var energy: Int
        get() = Int.MAX_VALUE
        set(_) {}
    override fun consumeEnergy(amount: Int) {}

    fun controls(player: Player, primary: Boolean, secondary: Boolean, up: Boolean) {
        if (!player.isAlive || player.isSpectator || isWreck) return
        when (getSeatIndex(player)) {
            0 -> {
                if (storm && primary) smokeScreen(level() as? ServerLevel ?: return)
                else drive.select(up,secondary)
            }
            1 -> {
                if (armament != null && player is ServerPlayer) {
                    val server = level() as? ServerLevel ?: return
                    if (player !== firingPlayer || server.gameTime > expires) armament.release()
                    armament.trigger(secondary) { launch(server, player, it) }
                    if (up) requestBelt(server, armament)
                    syncStorm(armament)
                }
                firingPlayer = player
                expires = level().gameTime + 4
                cannon = primary
                coax = secondary
            }
        }
    }

    override fun travel() {
        val engine = (engineInfo as? EngineInfo.Track) ?: EngineInfo.Track().also {
            it.energyCostRate = 0.0
            it.steeringSpeed = .06f
            engineInfo = it
        }
        engine.engineSoundVolume = 0f
        drive.travel(engine) { super.travel() }
    }

    // SBW normally pushes overlapping mobs away before checking for impact damage.
    // Keep both operations in the same tick, but register the strike before the push.
    override fun supportEntities() = Unit

    override fun crushEntities() {
        super.crushEntities()
        super.supportEntities()
    }

    override fun move(movementType: MoverType, movement: Vec3) {
        super.move(movementType, if (movementType == MoverType.SELF) drive.limitMovement(movement) else movement)
    }

    private fun eligible(p: Player) = p.isAlive && !p.isSpectator && !isWreck &&
        (p.mainHandItem.item is GunItem || (ModList.get().isLoaded("tacz") && TaczShieldAim.isGun(p.mainHandItem)))

    fun hatchInput(p: Player, active: Boolean): Boolean {
        val i = getSeatIndex(p) - 2
        if (i !in 0..1) return false
        val target = p.takeIf { active && eligible(it) }
        if (occupants[i] === target) return false
        occupants[i] = target
        return true
    }

    // Only the two hatch occupants are rendered.
    override fun shouldRiderSit() = false

    fun hideCabinHands(player: Player): Boolean {
        val side = getSeatIndex(player) - 2
        return !isWreck && side in 0..1 && lift[side] <= .03f
    }

    private var cabinViewer: Player? = null
    private var cabinSeat = -1

    fun updateCabinView(player: Player, firstPerson: Boolean) {
        val seat = getSeatIndex(player)
        if (!firstPerson || seat !in 2..3 || isWreck) {
            cabinViewer = null
            return
        }
        val entering = cabinViewer !== player || cabinSeat != seat
        cabinViewer = player
        cabinSeat = seat
        limitSideView(player, entering)
    }

    private fun limitSideView(player: Player, entering: Boolean) {
        if (player !== cabinViewer || getSeatIndex(player) != cabinSeat || !hideCabinHands(player)) return
        val center = getYaw(1f) + (if (cabinSeat == 2) -90f else 90f)
        val offset = Mth.wrapDegrees(player.yRot - center)
        val correction = (if (entering) 0f else offset.coerceIn(-90f,90f)) - offset
        player.yRot += correction
        player.yRotO += correction
    }

    override fun onPassengerTurned(entity: Entity) {
        super.onPassengerTurned(entity)
        if (entity is Player) limitSideView(entity, false)
    }

    override fun hidePassenger(index: Int) = when (index) {
        0, 1 -> true
        2, 3 -> lift[index - 2] < .1f
        else -> false
    }

    override fun positionRider(passenger: Entity, callback: MoveFunction) {
        val index = getSeatIndex(passenger)
        if (index in 2..3 && hasPassenger(passenger)) {
            val seat = computed().seats()[index]
            passengerPos(passenger, callback, seat.position.add(0.0, lift[index-2] * 1.13, 0.0), seat.transform)
            if (passenger is Player) {
                limitSideView(passenger, false)
                if (lift[index-2] >= .1f)
                    passenger.yBodyRot = if (passenger.isLocalPlayer) passenger.yRot else passenger.yHeadRot
            }
        } else super.positionRider(passenger, callback)
    }

    private fun point(t: Float, x: Double, y: Double, z: Double): Vec3 {
        val v = getVehicleTransform(t).transformPosition(Vector3d(x,y,z))
        return Vec3(v.x,v.y,v.z)
    }

    fun bore(t: Float): Vec3 {
        val d = EmplacementAimMath.direction(traverse(t), elevation(t))
        val v = getVehicleTransform(t).transformDirection(Vector3d(d.x,d.y,d.z))
        return Vec3(v.x,v.y,v.z).normalize()
    }

    private fun stormMuzzle(t: Float, side: Int) =
        mountingPoint(t, side * ROTOR_X, ROTOR_Y + BORE_RADIUS, 4.274)

    fun muzzle(t: Float) = if (storm) stormMuzzle(t, 0) else point(t,0.0,PIVOT_Y,PIVOT_Z).add(bore(t).scale(6.23))

    private fun coaxMuzzle(t: Float): Vec3 {
        // The original turret's muzzle_mg socket sits above the bore at the end of the short upper tube.
        val offset = Vector3d(0.0, 0.261804, 3.198991)
            .rotateX(Math.toRadians(elevation(t).toDouble()))
            .rotateY(Math.toRadians(-traverse(t).toDouble()))
        return point(t, offset.x, PIVOT_Y + offset.y, PIVOT_Z + offset.z)
    }

    internal fun ticksSinceCannonFire(partialTick: Double): Double {
        val firedAt = entityData.get(CANNON_FIRED_AT)
        if (firedAt == Long.MIN_VALUE) return Double.POSITIVE_INFINITY
        return (level().gameTime - firedAt).toDouble() + partialTick
    }

    fun barrelRecoil(t: Float): Double {
        val elapsed = ticksSinceCannonFire(t.toDouble())
        if (elapsed !in 0.0..<9.0) return 0.0
        val travel = 0.32
        if (elapsed <= 1.0) return travel * elapsed
        val progress = (elapsed - 1.0) / 8.0
        return travel * (1.0 - progress * progress * (3.0 - 2.0 * progress))
    }

    override fun getCameraPosition(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): Vec3? {
        if (isFirstPerson && !isWreck) {
            val index = getSeatIndex(player)
            val seatPosition = when (index) {
                0 -> point(partialTicks, .94, 2.26, 3.63)
                1 -> point(partialTicks, 0.0, 3.31, -.94)
                2, 3 -> {
                    val side = if (index == 2) 1.0 else -1.0
                    val hatch = opening(index - 2, partialTicks)
                    if (hatch > .03f) point(partialTicks, side * 1.61, 3.31 + .78 * hatch, -2.8)
                    else point(partialTicks, side * 2.55, 2.64, -2.8)
                }
                else -> null
            }
            if (seatPosition != null) {
                return BastionCameraShake.seatPosition(this, partialTicks, seatPosition, player.getViewVector(partialTicks))
            }
        }
        return super.getCameraPosition(partialTicks,player,zoom,isFirstPerson)
    }

    override fun getCameraRotation(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): Vec2? {
        if (isFirstPerson && !isWreck) {
            return BastionCameraShake.seatRotation(
                this, partialTicks, player.getViewYRot(partialTicks), player.getViewXRot(partialTicks)
            )
        }
        return super.getCameraRotation(partialTicks,player,zoom,isFirstPerson)
    }

    override fun baseTick() {
        oldYaw = traverse(1f)
        oldPitch = elevation(1f)
        currentYaw = entityData.get(YAW)
        currentPitch = entityData.get(PITCH)
        super.baseTick()
        if (storm && level().isClientSide) {
            previousRotation = rotation
            rotation = entityData.get(ROTOR_PHASE).toFloat()
        }
        if (cabinViewer?.vehicle !== this) cabinViewer = null
        if (level().isClientSide && (tickCount <= 1 || tickCount % 5 == 0)) {
            val ambient = level().getMaxLocalRawBrightness(blockPosition().above(2))
            lightsOn = ambient < (if (lightsOn) 10 else 8)
        }
        val pos = position()
        val displacement = previousTrackPos?.let { pos.subtract(it) }
        val continuous = displacement != null && displacement.lengthSqr() < 9.0
        val turn = if (continuous) Mth.wrapDegrees(yRot - previousTrackYaw) * .0352 else 0.0
        val forwardTravel = if (continuous) displacement!!.dot(getViewVector(1f)) else 0.0
        previousTrackPos = pos
        previousTrackYaw = yRot
        var mask = 0
        for (i in 0..1) {
            lastWheelAngle[i] = wheelAngle[i]
            val travel = forwardTravel + (if (i == 0) turn else -turn)
            wheelAngle[i] += (travel * 114.59).toFloat()
            val p = getNthEntity(i+2) as? Player
            if (p == null || p !== occupants[i] || !eligible(p)) occupants[i] = null
            val active = if (level().isClientSide && p?.isLocalPlayer != true)
                entityData.get(HATCH) and (1 shl i) != 0 else occupants[i] != null
            if (active) mask = mask or (1 shl i)
            lastLift[i] = lift[i]
            lift[i] = Mth.approach(lift[i], if (active) 1f else 0f, .2f)
        }
        val server = level() as? ServerLevel ?: return
        entityData.set(HATCH, mask)
        if (isWreck) armament?.release()
        if (isWreck) return
        val running = getNthEntity(0) != null && liters > 0f
        if (running != engineRunning) {
            engineRunning = running
            sound(server,position(),if (running) "bastion_engine_start" else "bastion_engine_stop",.45f)
        }
        if (burstDelay > 0) burstDelay--
        if (reload > 0 && --reload == 0 && reserve > 0) {
            entityData.set(RESERVE, reserve-1)
            entityData.set(LOADED, true)
        }
        val p = getNthEntity(1) as? Player ?: run {
            firingPlayer = null
            armament?.let { tickStorm(server,it) }
            return
        }
        val v = p.lookAngle
        if (!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite()) return
        val local = getVehicleTransform(1f).invert().transformDirection(Vector3d(v.x,v.y,v.z))
        val want = EmplacementAimMath.angles(Vec3(local.x,local.y,local.z))
        entityData.set(YAW, Mth.approach(oldYaw, want.x.coerceIn(-20f,20f), TRAVERSE_DEG_PER_SECOND / 20f))
        entityData.set(PITCH, Mth.approach(oldPitch, want.y.coerceIn(-25f,3f), ELEVATION_DEG_PER_SECOND / 20f))
        if (armament != null) return tickStorm(server,armament)
        if (p !== firingPlayer || server.gameTime > expires || !p.isAlive || p.isSpectator) return
        val tip = muzzle(1f)
        val d = bore(1f)
        if (cannon && loaded) {
            val shell = ModEntities.BASTION_SHELL.get().create(server) ?: return
            shell.emitterId = id
            shell.owner = p
            shell.setPos(tip)
            shell.setCustomGravity(.01f)
            shell.shoot(d.x,d.y,d.z,14f,0f)
            if (server.addFreshEntity(shell)) {
                entityData.set(CANNON_FIRED_AT, server.gameTime)
                entityData.set(LOADED,false)
                startReload(RELOAD_TICKS)
                ParticleTool.spawnBigCannonMuzzleParticles(d, tip, server, this)
                sound(server,tip,"bastion_cannon")
            }
        }
        if (coax && burstDelay == 0 && rounds > 0) {
            val coaxTip = coaxMuzzle(1f)
            val shot = ModEntities.SENTRY_BULLET.get().create(server) as? SentryBulletEntity ?: return
            shot.owner = p
            shot.emitterId = id
            shot.setPos(coaxTip)
            shot.setDamage(24f)
            shot.setCustomGravity(.01f)
            shot.shoot(d.x,d.y,d.z,14f,0f)
            if (server.addFreshEntity(shot)) {
                entityData.set(AMMO,rounds-1)
                burstDelay = 2
                sound(server,coaxTip,"bastion_coax",.58f)
            }
        }
    }

    private fun sound(server: ServerLevel, tip: Vec3, key: String, volume: Float = 1f) {
        ModSounds.EVENTS[key]?.let { server.playSound(null,tip.x,tip.y,tip.z,it.get(),SoundSource.NEUTRAL,volume,1f) }
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        super.addAdditionalSaveData(tag)
        drive.save(tag)
        armament?.let {
            tag.putInt("StormBelt",it.rounds)
            tag.putInt("StormBelts",it.belts)
            tag.putInt("StormMissiles",it.missiles)
            tag.putInt("StormSmoke",it.smoke)
            tag.putInt("StormReload",it.reload)
            tag.putInt("StormLaunchWait",it.missileDelay)
            tag.putInt("StormSmokeWait",it.smokeDelay)
        }
        tag.putBoolean("Loaded",loaded)
        tag.putInt("Rounds",rounds)
        tag.putInt("Reserve",reserve)
        tag.putInt("Reload",reload)
        tag.putFloat("Traverse",traverse(1f))
        tag.putFloat("Elevation",elevation(1f))
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        super.readAdditionalSaveData(tag)
        if (!tag.contains("Loaded")) return
        drive.load(tag)
        entityData.set(LOADED,tag.getBoolean("Loaded"))
        entityData.set(AMMO,tag.getInt("Rounds").coerceIn(0,2000))
        entityData.set(RESERVE,tag.getInt("Reserve").coerceIn(0,30))
        if (armament == null) startReload(tag.getInt("Reload"))
        else if (tag.contains("StormBelt")) {
            armament.restore(tag.getInt("StormBelt"),tag.getInt("StormBelts"),tag.getInt("StormMissiles"),
                tag.getInt("StormSmoke"),tag.getInt("StormReload"),tag.getInt("StormLaunchWait"),tag.getInt("StormSmokeWait"))
            syncStorm(armament)
        }
        entityData.set(YAW,tag.getFloat("Traverse").coerceIn(-20f,20f))
        entityData.set(PITCH,tag.getFloat("Elevation").coerceIn(-25f,3f))
    }
}

