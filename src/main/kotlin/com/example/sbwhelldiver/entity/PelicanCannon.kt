package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.TamableAnimal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4d
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.atan2

internal class PelicanCannon(private val aircraft: PelicanDeliveryEntity) {
    private var yaw = 0f
    private var pitch = 0f
    private var target: LivingEntity? = null
    private var scanAt = 0L
    private var lockAt = 0L
    private var fireAt = 0L
    private var burstAim: Vec3? = null
    private var roundsRemaining = 0
    private var nextBurstAt = 0L

    fun tick(world: ServerLevel, now: Long, displacement: Vec3) {
        val frame = Matrix4d().translate(aircraft.x, aircraft.y, aircraft.z)
            .rotateY(-aircraft.yRot * Mth.DEG_TO_RAD.toDouble())
            .rotateX(aircraft.flightPitch(0f) * Mth.DEG_TO_RAD.toDouble())
            .rotateZ(aircraft.flightRoll(0f) * Mth.DEG_TO_RAD.toDouble())
        val inverse = Matrix4d(frame).invert()
        val mount = worldPoint(frame, YAW_PIVOT)
        val owner = aircraft.deployer?.let(world::getEntity) as? LivingEntity
        fun allowed(entity: LivingEntity) = entity.isAlive && entity !is Player &&
            !(entity is TamableAnimal && entity.isTame) && CombatHostility.isHostileTo(entity, owner)

        if (target?.let { !it.isAlive || it.distanceToSqr(mount) > RANGE * RANGE } == true) target = null
        if (roundsRemaining == 0 && now >= scanAt) {
            scanAt = now + SEARCH_TICKS
            target = target?.takeIf { allowed(it) && firingArc(inverse, it.boundingBox.center) &&
                canSee(world, mount, it.boundingBox.center) }
            if (target == null) {
                target = world.getEntitiesOfClass(LivingEntity::class.java, aircraft.boundingBox.inflate(RANGE)) {
                    it.distanceToSqr(mount) <= RANGE * RANGE && firingArc(inverse, it.boundingBox.center) && allowed(it)
                }.sortedBy { it.distanceToSqr(mount) }
                    .take(MAX_LOS_CHECKS).firstOrNull { canSee(world, mount, it.boundingBox.center) }
                lockAt = now + AIM_TICKS
            }
        }
        val enemy = target
        val center = enemy?.boundingBox?.center?.takeIf { firingArc(inverse, it) }
        val lead = if (enemy != null && center != null) {
            center.add(enemy.deltaMovement.subtract(displacement).scale(mount.distanceTo(center) / MUZZLE_SPEED))
                .takeIf { firingArc(inverse, it) } ?: center
        } else null
        // Complete the burst on the last aim point if the first round takes out the target.
        val continuing = roundsRemaining > 0
        val aimPoint = lead ?: burstAim
        val desired = aimPoint?.let { aim(inverse, it) }
        yaw = Mth.approach(yaw, desired?.first?.coerceIn(-YAW_LIMIT, YAW_LIMIT) ?: 0f, TURN_STEP)
        pitch = Mth.approach(pitch, desired?.second?.coerceIn(0f, PITCH_LIMIT) ?: 0f, TURN_STEP)
        aircraft.setCannonAngles(yaw, pitch)
        if (aimPoint == null || desired == null || now < fireAt) return
        if (!continuing) {
            if (lead == null || now < lockAt || now < nextBurstAt) return
            if (abs(yaw - desired.first) > AIM_TOLERANCE || abs(pitch - desired.second) > AIM_TOLERANCE) return
        }

        val gun = Matrix4d(frame).translate(YAW_PIVOT).rotateY(-yaw * Mth.DEG_TO_RAD.toDouble())
            .translate(PITCH_OFFSET).rotateX(pitch * Mth.DEG_TO_RAD.toDouble())
        val muzzle = worldPoint(gun, MUZZLE_OFFSET)
        // Only the initial round needs a fresh lock. Later rounds can strike cover that moves into the burst.
        val clear = if (continuing) isLoadedCannonPath(world, muzzle, aimPoint)
            else canSee(world, muzzle, center ?: aimPoint)
        if (!clear) {
            target = null
            finishBurst()
            return
        }
        val projectile = ModEntities.PELICAN_CANNON_ROUND.get().create(world) ?: return
        projectile.owner = aircraft
        projectile.setPos(muzzle.x, muzzle.y, muzzle.z)
        val bore = worldPoint(gun, Vector3d(0.0, 0.0, 1.0)).subtract(worldPoint(gun, Vector3d())).normalize()
        projectile.shoot(bore.x, bore.y, bore.z, MUZZLE_SPEED, 0f)
        projectile.deltaMovement = projectile.deltaMovement.add(displacement)
        if (!world.addFreshEntity(projectile)) return
        for ((event, gain) in SHOT_SOUND_LAYERS) {
            val sound = ModSounds.EVENTS.getValue(event).get()
            world.playSound(null, muzzle.x, muzzle.y, muzzle.z, sound, SoundSource.HOSTILE, gain, 1f)
        }
        if (!continuing) {
            roundsRemaining = BURST_ROUNDS
            nextBurstAt = now + FIRE_WINDOW_TICKS + AIM_TICKS
        }
        burstAim = aimPoint
        fireAt = now + SHOT_INTERVAL_TICKS
        if (--roundsRemaining == 0) finishBurst()
    }

    private fun finishBurst() {
        roundsRemaining = 0
        burstAim = null
    }

    private fun firingArc(inverse: Matrix4d, point: Vec3): Boolean {
        val (bearing, elevation) = aim(inverse, point)
        return abs(bearing) <= YAW_LIMIT && elevation in 0f..PITCH_LIMIT
    }

    private fun aim(inverse: Matrix4d, point: Vec3): Pair<Float, Float> {
        val local = inverse.transformPosition(Vector3d(point.x, point.y, point.z)).sub(YAW_PIVOT)
        val bearing = -Math.toDegrees(atan2(local.x, local.z)).toFloat()
        local.rotateY(bearing * Mth.DEG_TO_RAD.toDouble()).sub(PITCH_OFFSET)
        val elevation = -Math.toDegrees(atan2(local.y, Math.hypot(local.x, local.z))).toFloat()
        return bearing to elevation
    }

    private fun canSee(world: ServerLevel, from: Vec3, to: Vec3): Boolean {
        return isLoadedCannonPath(world, from, to) &&
            world.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, aircraft)).type == HitResult.Type.MISS
    }

    private fun worldPoint(frame: Matrix4d, local: Vector3d): Vec3 {
        val p = frame.transformPosition(Vector3d(local))
        return Vec3(p.x, p.y, p.z)
    }

    companion object {
        // shuttle_gunship_turret_hmg: SensorEye, WeaponData and ProjectileWeapon snapshots.
        // vehicle_shuttle event 2370191802. Wwise branch gains in linear units.
        private val SHOT_SOUND_LAYERS = listOf(
            "pelican_cannon_fire" to .71f,
            "pelican_cannon_discharge" to .25f,
            "pelican_cannon_tail" to .45f,
        )
        private const val RANGE = 200.0
        private const val YAW_LIMIT = 105f
        private const val PITCH_LIMIT = 90f
        private const val TURN_STEP = 120f / 20f
        private const val SHOT_INTERVAL_TICKS = 20 * 60 / 300
        // BehaviorId_shuttle_turret (645): aim for 1.5 s, then fire for 0.5 s.
        private const val AIM_TICKS = 30
        private const val FIRE_WINDOW_TICKS = 10
        private const val BURST_ROUNDS = (FIRE_WINDOW_TICKS + SHOT_INTERVAL_TICKS - 1) / SHOT_INTERVAL_TICKS
        private const val AIM_TOLERANCE = .4f
        private const val SEARCH_TICKS = 8
        private const val MAX_LOS_CHECKS = 8
        private const val MUZZLE_SPEED = 1021f / 20f
        private val YAW_PIVOT = Vector3d(0.0, 20.53085 / 16, (16 + 59.76194) / 16)
        private val PITCH_OFFSET = Vector3d(0.0, (17.18099 - 20.53085) / 16, (55.52456 - 59.76194) / 16)
        private val MUZZLE_OFFSET = Vector3d(.00479 / 16, (16.24122 - 17.18099) / 16, (82.79072 - 55.52456) / 16)
    }
}

internal fun isLoadedCannonPath(world: ServerLevel, from: Vec3, to: Vec3): Boolean = BlockGetter.traverseBlocks(
    from, to, world,
    { level, pos -> if (level.hasChunkAt(pos)) null else false },
    { true }
)
