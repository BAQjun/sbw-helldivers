package com.example.sbwhelldiver.entity

import net.minecraft.util.Mth
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.AABB
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import kotlin.math.*

// combat_walker root displacement and duration, in PatriotTracks direction order.
// The walk blend uses move_speed / 4. Use 4 m/s as the forward calibration
// and preserve the relative speed of each clip at the same playback rate.
internal object WalkerMotion {
    private class Clip(val stride: Double, val seconds: Double)
    private val clips = arrayOf(
        Clip(4.9488816, 1.6166667), // walk_fwd
        Clip(3.9596856, 1.3), // walk_fwd_lft
        Clip(2.0001830, 0.98333335), // walk_lft
        Clip(3.9599014, 1.3), // walk_bck_lft
        Clip(4.9491870, 1.6166667), // walk_bck
        Clip(3.9596856, 1.3), // walk_bck_rgt
        Clip(1.9998779, 0.98333335), // walk_rgt
        Clip(3.9594699, 1.3), // walk_fwd_rgt
    )
    private val playback = 4.0 * clips[0].seconds / clips[0].stride
    fun stride(direction: Int) = clips[direction].stride
    fun direction(x: Double, z: Double) = round(atan2(x,z)*4/PI).toInt() and 7

    fun target(x: Double, z: Double): Vec3 {
        if (x == 0.0 && z == 0.0) return Vec3.ZERO
        val clip = clips[direction(x,z)]
        return Vec3(x,0.0,z).normalize().scale(playback * clip.stride / (20.0 * clip.seconds))
    }
}

class PatriotGait {
    private var last: Vec3? = null
    private var yaw = 0f
    private var phase = 0.0
    private var direction = 10
    private var blend = 1.0
    private val pose = PatriotTracks.loops[10].copyOf(7)
    private val from = pose.copyOf()
    private val old = pose.copyOf()
    private val current = pose.copyOf()
    private val lifted = BooleanArray(2)
    private val ground = DoubleArray(2)

    fun sample(i: Int, t: Float) = old[i] + (current[i]-old[i])*t

    private var supportedTicks = 0
    private var stride = 1.0
    private var slopeTicks = 0
    private var bodyY = 0.0
    private var lastStomp = -1
    private var oldLean = 0.0
    private var forward = 0.0
    private var oldBob = 0.0
    private var attackBob = 0.0
    fun lean(t: Float) = oldLean + (forward-oldLean)*t
    fun stompBob(t: Float) = oldBob + (attackBob-oldBob)*t

    // combat_walker/animations/stomp, retargeted at 20 Hz. Left ankle XYZ,
    // pelvis elevation and forward travel. Impact at source frame 7/30 s.
    private companion object {
        val stomp = arrayOf(
            doubleArrayOf(0.8656, 0.0002, -0.0038, 0.0000, 0.0000),
            doubleArrayOf(0.8200, 0.5340, 0.5000, 0.1439, 0.0733),
            doubleArrayOf(0.7100, 1.1140, 0.7600, 0.2235, -0.0437),
            doubleArrayOf(0.4772, 1.3565, 1.0652, 0.2300, -0.0722),
            doubleArrayOf(0.2090, 0.9172, 1.5450, 0.1719, 0.3620),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.0712, 0.7471),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.2764, 0.8004),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.2127, 0.7640),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.1663, 0.7589),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.1313, 0.7654),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.1056, 0.7673),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.0892, 0.7664),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.0770, 0.7665),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.0726, 0.7651),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.0837, 0.7533),
            doubleArrayOf(0.2000, 0.0000, 1.4900, -0.1007, 0.7042),
            doubleArrayOf(0.1978, 0.0000, 1.4934, -0.0616, 0.6490),
            doubleArrayOf(0.1983, 0.1291, 1.3605, 0.0315, 0.6144),
            doubleArrayOf(0.2074, 0.2203, 1.1642, 0.1203, 0.6007),
            doubleArrayOf(0.2610, 0.1969, 0.9803, 0.1592, 0.6005),
            doubleArrayOf(0.3538, 0.1652, 0.7917, 0.1619, 0.5971),
            doubleArrayOf(0.4672, 0.1286, 0.5992, 0.1579, 0.5840),
            doubleArrayOf(0.5822, 0.0915, 0.3766, 0.1490, 0.5597),
            doubleArrayOf(0.7426, 0.0392, 0.0860, 0.1286, 0.5167),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0915, 0.4576),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0464, 0.3824),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0150, 0.3045),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0073, 0.2258),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0035, 0.1487),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0012, 0.0829),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0003, 0.0349),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0000, 0.0075),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0000, -0.0002),
            doubleArrayOf(0.8670, 0.0000, 0.0000, 0.0000, 0.0000),
        )
    }

    // TrampleComponentData specifies a 0.5 m pad on each foot. Probe across
    // the sole so a block edge under one toe still supports the foot.
    private fun support(e: PatriotEntity, center: Vec3): Vec3? {
        var best: Vec3? = null
        for (offset in probes) {
            val p = center.add(offset)
            val hit = e.level().clip(ClipContext(p.add(0.0,1.06,0.0),p.add(0.0,-2.1,0.0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,e))
            if (hit.type != HitResult.Type.MISS && !hit.isInside && hit.location.y > (best?.y ?: -Double.MAX_VALUE))
                best = hit.location
        }
        return best
    }

    private val probes = arrayOf(Vec3.ZERO,Vec3(.48,0.0,0.0),Vec3(-.48,0.0,0.0),
        Vec3(0.0,0.0,.48),Vec3(0.0,0.0,-.48))

    // OverlapDamageComponentData is Z-up. Test the oriented box against the
    // target AABB on both pairs of horizontal axes, even on diagonal strides.
    private fun strike(e: PatriotEntity, at: Vec3, active: Boolean) {
        val driver = e.getNthEntity(0) as? Player ?: return
        if (!e.operational || !driver.isAlive || driver.isSpectator) return
        val angle = e.yRot*Mth.DEG_TO_RAD
        val c = abs(cos(angle.toDouble()))
        val s = abs(sin(angle.toDouble()))
        val level = e.level()
        val area = AABB(at.x-1.1,at.y-.2,at.z-1.1,at.x+1.1,at.y+.8,at.z+1.1)
        for (mob in level.getEntitiesOfClass(LivingEntity::class.java,area)) {
            if (!mob.isAlive || mob.isSpectator || mob === driver || mob.rootVehicle === e || driver.isAlliedTo(mob)) continue
            val box = mob.boundingBox
            val avatar = mob is Player
            val x = if (avatar) .65 else .60
            val z = if (avatar) .80 else .75
            val h = if (avatar) .80 else .40
            val d = box.center.subtract(at)
            val local = d.yRot(angle)
            val dx = box.xsize*.5
            val dz = box.zsize*.5
            if (box.minY > at.y+h || box.maxY < at.y-.05 ||
                abs(d.x)>dx+c*x+s*z || abs(d.z)>dz+s*x+c*z ||
                abs(local.x)>x+c*dx+s*dz || abs(local.z)>z+s*dx+c*dz) continue
            val contact = Vec3(at.x.coerceIn(box.minX,box.maxX),at.y+.2,at.z.coerceIn(box.minZ,box.maxZ))
            if (level.clip(ClipContext(at.add(0.0,.2,0.0),contact,ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,e)).type != HitResult.Type.MISS) continue
            mob.hurt(e.damageSources().playerAttack(driver),if (active) 32f else 10f)
        }
    }

    // Combat walker event 165279848 combines an impact and a surface switch (981733547).
    private fun step(e: PatriotEntity, at: Vec3, active: Boolean) {
        val world = e.level() as? ServerLevel ?: return
        val pos = net.minecraft.core.BlockPos.containing(at.x,at.y-.02,at.z)
        val state = world.getBlockState(pos)
        val material = when {
            world.getFluidState(pos.above()).`is`(net.minecraft.tags.FluidTags.WATER) -> "water"
            state.`is`(net.minecraft.tags.BlockTags.ICE) -> "ice"
            state.`is`(net.minecraft.tags.BlockTags.PLANKS) || state.`is`(net.minecraft.tags.BlockTags.LOGS) -> "wood"
            state.`is`(net.minecraft.tags.BlockTags.DIRT) -> "dirt"
            else -> when (state.soundType) {
                net.minecraft.world.level.block.SoundType.METAL, net.minecraft.world.level.block.SoundType.CHAIN -> "metal"
                net.minecraft.world.level.block.SoundType.WOOD -> "wood"
                net.minecraft.world.level.block.SoundType.GRASS -> "dirt"
                net.minecraft.world.level.block.SoundType.SNOW -> "snow"
                net.minecraft.world.level.block.SoundType.SAND -> "sand"
                net.minecraft.world.level.block.SoundType.GRAVEL, net.minecraft.world.level.block.SoundType.GLASS -> "gravel"
                net.minecraft.world.level.block.SoundType.SLIME_BLOCK -> "flesh"
                else -> "stone"
            }
        }
        fun play(key: String, volume: Float) {
            val sound = com.example.sbwhelldiver.init.ModSounds.EVENTS.getValue(key).get()
            world.playSound(null,at.x,at.y,at.z,sound,net.minecraft.sounds.SoundSource.NEUTRAL,volume,1f)
        }
        if (active) {
            // Wwise 4174136534 shares the terrain switch with normal walking.
            play("patriot_stomp",.8f)
            play("patriot_stomp_tail",.38f)
        } else play("patriot_step",.65f)
        play("patriot_step_$material",.42f)
    }

    fun tick(e: PatriotEntity) {
        val p = e.position()
        val prior = last
        last = p
        val turn = Mth.wrapDegrees(e.yRot-yaw)
        yaw = e.yRot
        if (prior == null || prior.distanceToSqr(p)>4.0) {
            lifted.fill(false)
            stride = 1.0
            slopeTicks = 0
            ground.fill(p.y)
            bodyY = p.y
            supportedTicks = 0
            return
        }
        val local = p.subtract(prior).multiply(1.0,0.0,1.0).yRot(yaw*Mth.DEG_TO_RAD)
        val distance = local.length()
        val age = e.stompAge
        val attacking = age in stomp.indices && !e.isWreck
        supportedTicks = if (e.onGround()) 4 else max(0,supportedTicks-1)
        val grounded = supportedTicks > 0 && p.y-prior.y > -.8
        // Probe one stride ahead before the vehicle collision box climbs.
        // Use hysteresis across landings to avoid switching stride every step.
        if (grounded && distance>.001 && !attacking) {
            val ahead = support(e,p.add(local.normalize().scale(1.15).yRot(-yaw*Mth.DEG_TO_RAD)))
            if (abs(p.y-prior.y)>.12 || (ahead!=null && abs(ahead.y-p.y)>.28))
                slopeTicks = 10
        }
        val factor = if (slopeTicks>0) .62 else 1.0
        stride += (factor-stride).coerceIn(-.08,.05)
        if (slopeTicks>0) slopeTicks--
        val next = when {
            !grounded || attacking -> 10
            distance > .001 -> WalkerMotion.direction(local.x,local.z)
            abs(turn) > .1f -> if (turn < 0) 8 else 9
            else -> 10
        }
        if (next != direction) {
            pose.copyInto(from)
            direction = next
            blend = 0.0
        }
        blend = min(1.0,blend+.2)
        val advance = when(next) {
            10 -> 0.0
            8,9 -> abs(turn)/90.0
            else -> distance / WalkerMotion.stride(next)
        }
        phase = (phase + (if (next in 0..7) advance/stride else advance)) % 1.0
        val loop = PatriotTracks.loops[next]
        val frame = (phase*32).toInt()
        val t = phase*32-frame
        current.copyInto(old)
        for (i in pose.indices) {
            val v = loop[7*frame+i]*(1-t)+loop[7*((frame+1)%32)+i]*t
            pose[i] = from[i]+(v-from[i])*blend
        }
        pose.copyInto(current)
        if (!attacking && stride<1.0) {
            for (j in intArrayOf(1,4)) {
                val rest = if (j==1) .867 else -.867
                current[j] = rest+(current[j]-rest)*stride
                current[j+2] *= stride
                current[j+1] *= 1.0+1.1*(1.0-stride)
            }
        }
        oldLean = forward
        oldBob = attackBob
        forward = 0.0
        attackBob = 0.0
        if (attacking) {
            val key = stomp[age]
            val weight = min(1.0,age*.5)
            for (i in 1..3) current[i] += (key[i-1]-current[i])*weight
            attackBob = key[3]
            forward = key[4]
        }
        val impact = attacking && age >= 5 && lastStomp in 0..4
        lastStomp = age
        val lead = local.normalize().scale(.40).yRot(-yaw*Mth.DEG_TO_RAD)
        var reachLimit = Double.POSITIVE_INFINITY
        for (side in 0..1) {
            val j = 1+side*3
            val foot = p.add(Vec3(current[j],0.0,current[j+2]).yRot(-yaw*Mth.DEG_TO_RAD))
            val surface = if (grounded || attacking) support(e,foot) else null
            val lift = current[j+1]
            val floor = surface?.y ?: if (grounded) ground[side].coerceIn(p.y-1.0,p.y+.5) else p.y
            val ahead = if (grounded && lift>.06 && distance>.001) support(e,foot.add(lead)) else null
            val target = max(floor,ahead?.y ?: floor)
            ground[side] = max(floor,ground[side]+(target-ground[side]).coerceIn(-.32,.35))
            current[j+1] += ground[side]-p.y

            val live = !e.isWreck && e.limb(side+2)>0
            if (attacking || !live || !grounded) lifted[side] = false
            else if (lift>.085 && next!=10) lifted[side] = true
            val strong = impact && side==0
            if (live && surface != null && (strong || (lifted[side] && lift<=.05 && ground[side]-floor<.12))) {
                lifted[side] = false
                if (!e.level().isClientSide) {
                    step(e,surface,strong)
                    if (strong || distance>.001) strike(e,Vec3(foot.x,floor,foot.z),strong)
                }
            }
            val dx = current[j] - if (side == 0) .867 else -.867
            val dz = current[j+2]+.619-forward
            val reach = sqrt(max(0.0,2.10*2.10 - dx*dx - dz*dz))
            reachLimit = min(reachLimit,ground[side]+lift+reach-1.906)
        }
        // Smooth world height, not the offset from a chassis that jumps a whole
        // block at a time. Never force a full-height reset on consecutive risers.
        val desired = min(ground.average()+pose[0],reachLimit.coerceAtLeast(ground.max()-.65))
        bodyY = if (grounded) (bodyY+(desired-bodyY).coerceIn(-.20,.24)).coerceIn(p.y-1.55,p.y+.65)
            else p.y+pose[0]
        current[0] = bodyY-p.y+attackBob
    }
}
