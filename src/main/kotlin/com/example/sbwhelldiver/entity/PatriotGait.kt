package com.example.sbwhelldiver.entity

import net.minecraft.util.Mth
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.*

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

    private fun floorAt(e: PatriotEntity, local: Vec3): Double? {
        val p = e.position().add(local.yRot(-e.yRot*Mth.DEG_TO_RAD))
        val hit = e.level().clip(ClipContext(p.add(0.0,1.06,0.0), p.add(0.0,-1.12,0.0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,e))
        return if (hit.type == HitResult.Type.MISS || hit.isInside) null else hit.location.y
    }

    // Combat walker event 165279848 combines an impact and a surface switch (981733547).
    private fun step(e: PatriotEntity, at: Vec3) {
        val world = e.level()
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
            world.playLocalSound(at.x,at.y,at.z,sound,net.minecraft.sounds.SoundSource.NEUTRAL,volume,1f,false)
        }
        play("patriot_step",.65f)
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
            ground.fill(p.y)
            return
        }
        val local = p.subtract(prior).multiply(1.0,0.0,1.0).yRot(yaw*Mth.DEG_TO_RAD)
        val distance = local.length()
        val next = when {
            !e.onGround() -> 10
            distance > .001 -> round(atan2(local.x,local.z)*4/PI).toInt() and 7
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
            0,4 -> distance/4.95
            2,6 -> distance/2.0
            else -> distance/3.96
        }
        phase = (phase + advance) % 1.0
        val loop = PatriotTracks.loops[next]
        val frame = (phase*32).toInt()
        val t = phase*32-frame
        current.copyInto(old)
        for (i in pose.indices) {
            val v = loop[7*frame+i]*(1-t)+loop[7*((frame+1)%32)+i]*t
            pose[i] = from[i]+(v-from[i])*blend
        }
        pose.copyInto(current)
        for (side in 0..1) {
            val j = 1+side*3
            val foot = Vec3(pose[j],0.0,pose[j+2])
            val surface = floorAt(e,foot)
            val floor = surface ?: p.y
            if (next == 10 || e.isWreck || e.limb(side+2) <= 0) {
                lifted[side] = false
            } else if (pose[j+1] > .12) {
                lifted[side] = true
            } else if (lifted[side] && pose[j+1] <= .045 && surface != null) {
                lifted[side] = false
                val at = p.add(foot.yRot(-yaw*Mth.DEG_TO_RAD))
                step(e, Vec3(at.x, surface, at.z))
            }
            val lead = local.normalize().scale(.60)
            val toe = floorAt(e,foot.add(lead)) ?: floor
            val landing = if (pose[j+1] > .08) floorAt(e,foot.add(lead.scale(1.65))) else null
            val target = if (e.onGround()) max(max(floor,toe),landing ?: floor) else p.y
            // Keep the support foot on its own block while the other foot clears the riser.
            ground[side] += (target-ground[side]).coerceIn(-.24,.32)
            if (!e.onGround() || abs(p.y-ground[side])>1.1) ground[side]=p.y
            current[j+1] += ground[side]-p.y
        }
        current[0] += (ground.average()-p.y).coerceIn(-1.0,.65)
        // Lower the hips on long strides and split levels so both soles stay in reach.
        for (side in 0..1) {
            val j = 1+side*3
            val dx = current[j] - if (side == 0) .867 else -.867
            val dz = current[j+2]+.619
            val reach = sqrt(max(0.0,2.10*2.10 - dx*dx - dz*dz))
            current[0] = min(current[0],current[j+1]+reach-1.906)
        }
    }
}
