package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.data.vehicle.subdata.EngineInfo
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.nbt.CompoundTag
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraftforge.fml.loading.FMLEnvironment
import com.example.sbwhelldiver.LOGGER

// Selector R/N/D/1/2 is independent of the automatic gearbox's internal speeds.
internal class VehicleDrive(
    val vehicle: VehicleEntity,
    private val selectorKey: EntityDataAccessor<Int>,
    private val gearKey: EntityDataAccessor<Int>,
    private val ratioKey: EntityDataAccessor<Float>,
    private val fuelKey: EntityDataAccessor<Float>,
    private val spec: Spec,
    private val massKg: Float,
    private val forwardLimitKmh: Float = spec.forwardLimitKmh
) {
    // Engine and transmission values are from *.physics.main. Radius follows the model.
    // Forward speed references are calibrated separately for the SBW drivetrain.
    enum class Spec(
        val ratios: FloatArray,
        val finalDrive: Float,
        val radius: Float,
        val peakTorque: Float,
        val idleTorqueFactor: Float,
        val redlineTorqueFactor: Float,
        val idleResistance: Float,
        val peakResistance: Float,
        val redlineResistance: Float,
        val clutchSlipRpm: Float,
        val downshift: Float,
        val shiftTicks: Int,
        val forwardLimitKmh: Float

    ) {
        TANK(
            floatArrayOf(2.5f, 0f, 2.25f, 1.5f, 1f), 16f, .58f, 4000f,
            idleTorqueFactor = 1f, redlineTorqueFactor = .5f,
            idleResistance = .25f, peakResistance = .35f, redlineResistance = .9f,
            clutchSlipRpm = 400f, downshift = 1400f, shiftTicks = 8, forwardLimitKmh = 32f
        ),
        FRV(
            floatArrayOf(2.5f, 0f, 3.15f, 1.95f, 1.35f, .9f), 10f, .588f, 750f,
            idleTorqueFactor = .85f, redlineTorqueFactor = .2f,
            idleResistance = 0f, peakResistance = .15f, redlineResistance = .30f,
            clutchSlipRpm = 1350f, downshift = 1800f, shiftTicks = 6, forwardLimitKmh = 85f
        );

        private val balanceRpm = run {
            val peakNet = 1f - peakResistance
            val redlineNet = redlineTorqueFactor - redlineResistance
            Mth.lerp(peakNet / (peakNet - redlineNet), PEAK_TORQUE_RPM, MAX_RPM)
        }

        fun grossTorqueAt(rpm: Float): Float =
            peakTorque * interpolate(rpm, idleTorqueFactor, 1f, redlineTorqueFactor)

        fun driveTorqueAt(gearedRpm: Float): Float {
            // Use the full-throttle balance point at SBW's existing speed reference.
            // At low speed, let the slipping clutch raise the effective engine RPM.
            val rpm = if (gearedRpm <= PEAK_TORQUE_RPM) {
                maxOf(gearedRpm, IDLE_RPM + clutchSlipRpm)
            } else {
                Mth.lerp(highRpmFraction(gearedRpm), PEAK_TORQUE_RPM, balanceRpm)
            }
            val resistance = peakTorque * interpolate(rpm, idleResistance, peakResistance, redlineResistance)
            return (grossTorqueAt(rpm) - resistance).coerceAtLeast(0f)
        }

        private fun interpolate(rpm: Float, idle: Float, peak: Float, redline: Float): Float =
            if (rpm <= PEAK_TORQUE_RPM)
                Mth.lerp((rpm - IDLE_RPM) / (PEAK_TORQUE_RPM - IDLE_RPM), idle, peak)
            else
                Mth.lerp(highRpmFraction(rpm), peak, redline)

        private fun highRpmFraction(rpm: Float): Float =
            (rpm - PEAK_TORQUE_RPM) / (MAX_RPM - PEAK_TORQUE_RPM)
    }

    private companion object {
        const val IDLE_RPM = 650f
        const val PEAK_TORQUE_RPM = 2000f
        const val MAX_RPM = 5000f
        const val UPSHIFT_RPM = 3500f
        const val TICKS_PER_SECOND_SQUARED = 400f
        const val KMH_PER_BLOCK_PER_TICK = 72f
        // Base-game Bastion speed references from the driver speedometer.
        const val TANK_FIRST_GEAR_KMH = 20f
        const val TANK_REVERSE_KMH = 18f
        const val FRV_GEAR_REFERENCE_KMH = 100f
    }

    val selector get() = vehicle.entityData.get(selectorKey)
    val gearIndex get() = vehicle.entityData.get(gearKey)
    val displaySelector get() = if (selector == 2 && gearIndex == 0) 0 else selector
    val liters get() = vehicle.entityData.get(fuelKey)
    private val referenceSpeedKmh = if (spec == Spec.TANK) TANK_FIRST_GEAR_KMH else FRV_GEAR_REFERENCE_KMH
    private val referenceRatio = if (spec == Spec.TANK) spec.ratios[2] else spec.ratios.last()
    private val rpmFactor = MAX_RPM / (referenceSpeedKmh / KMH_PER_BLOCK_PER_TICK * referenceRatio)

    private fun gearedSpeed(ratio: Float): Float =
        if (gearIndex == 0 && spec == Spec.TANK) TANK_REVERSE_KMH / KMH_PER_BLOCK_PER_TICK
        else MAX_RPM / (rpmFactor * ratio)

    private fun driveSpeed(ratio: Float): Float {
        val speed = gearedSpeed(ratio)
        return if (gearIndex == 0) speed else speed.coerceAtMost(forwardLimitKmh / KMH_PER_BLOCK_PER_TICK)
    }

    val rpm get() = rpmAt(vehicle.deltaMovement.horizontalDistance().toFloat())
    fun rpmAt(speed: Float): Float {
        val ratio = ratio()
        if (ratio == 0f) return IDLE_RPM
        return (speed / gearedSpeed(ratio) * MAX_RPM).coerceIn(IDLE_RPM, MAX_RPM)
    }
    private var remaining = 0
    private var previousRatio = 0f
    private var driveTick = Int.MIN_VALUE
    private var speedLimit = Double.POSITIVE_INFINITY
    private var previousMoveTick = Int.MIN_VALUE
    private var previousMoveStart = Vec3.ZERO

    private fun selectedGear(position: Int, automatic: Int) = when (position) {
        2 -> automatic.coerceIn(2,spec.ratios.lastIndex)
        3,4 -> position - 1
        else -> position
    }

    fun select(up: Boolean, down: Boolean) {
        if (up == down || vehicle.isWreck) return
        val next = (selector + if (up) 1 else -1).coerceIn(0,4)
        if (next == selector) return
        vehicle.entityData.set(selectorKey,next)
        shiftTo(selectedGear(next,gearIndex))
    }

    private fun shiftTo(next: Int) {
        if (gearIndex == next) return
        if (gearIndex < 2 || next < 2) {
            remaining = 0
            vehicle.entityData.set(ratioKey,0f)
            vehicle.power = 0f
            vehicle.deltaRot = 0f
        } else {
            previousRatio = ratio()
            vehicle.entityData.set(ratioKey,previousRatio)
            remaining = spec.shiftTicks
        }
        vehicle.entityData.set(gearKey,next)
    }

    // Zero means the clutch is engaged. Replicate the intermediate ratio alongside
    // SBW's synchronized power so the client never applies the new gear prematurely.
    private fun ratio() = vehicle.entityData.get(ratioKey).takeIf { it > 0f } ?: spec.ratios[gearIndex]

    private fun advanceShift() {
        val before = ratio()
        remaining--
        val target = spec.ratios[gearIndex]
        val after = Mth.lerp(remaining.toFloat()/spec.shiftTicks,target,previousRatio)
        // Preserve the target speed across each clutch step.
        vehicle.power = (vehicle.power * driveSpeed(before) / driveSpeed(after)).coerceIn(-1f,1f)
        vehicle.entityData.set(ratioKey,if (remaining == 0) 0f else after)
    }

    fun travel(engine: EngineInfo.Wheel, move: () -> Unit) = with(vehicle) {
        if (!level().isClientSide && !isWreck) {
            if (selector == 2) {
                if (backInputDown && getNthEntity(0) != null) shiftTo(0)
                else if (gearIndex == 0) shiftTo(2)
            }
            if (remaining > 0) advanceShift()
            else if (selector == 2 && gearIndex >= 2) {
                if (rpm >= UPSHIFT_RPM && gearIndex < spec.ratios.lastIndex) shiftTo(gearIndex+1)
                else if (rpm <= spec.downshift && gearIndex > 2) shiftTo(gearIndex-1)
            }
        }
        val enabled = getNthEntity(0) != null && !isWreck && liters > 0 && gearIndex != 1
        val forward = forwardInputDown
        val back = backInputDown
        val left = leftInputDown
        val right = rightInputDown
        val sprint = sprintInputDown
        forwardInputDown = enabled && gearIndex >= 2 && forward && !back
        backInputDown = enabled && gearIndex == 0 && back
        val throttling = forwardInputDown || backInputDown
        sprintInputDown = false
        if (!enabled || (gearIndex == 0) != back) power = 0f
        if (!enabled) {
            leftInputDown = false
            rightInputDown = false
            deltaRot = 0f
        }
        val ratio = ratio()
        val terminal = if (enabled) driveSpeed(ratio) else 0f
        // Both SBW engines retain .79 * 1.05 of straight-line speed and add .15 * rate.
        val rate = terminal * ((1f - .79f * 1.05f) / .15f)
        engine.maxForwardSpeedRate = rate
        engine.maxBackwardSpeedRate = rate
        val gearedRpm = rpm
        val torqueToSpeed = spec.finalDrive * ratio / (spec.radius * massKg * TICKS_PER_SECOND_SQUARED)
        val speedGain = spec.driveTorqueAt(gearedRpm) * torqueToSpeed
        engine.increment = if (enabled) speedGain / terminal else 0f
        // SBW uses decrement to build reverse power, including when backing from rest.
        engine.decrement = engine.increment
        val speedBeforeEngine = deltaMovement.horizontalDistance()
        // Include fluid traction and residual engine power while coasting.
        speedLimit = if (enabled && (throttling || power != 0f)) {
            maxOf(speedBeforeEngine, minOf(terminal.toDouble(), speedBeforeEngine + if (throttling) speedGain else 0f))
        } else {
            Double.POSITIVE_INFINITY
        }
        driveTick = tickCount
        try {
            move()
        } finally {
            forwardInputDown = forward
            backInputDown = back
            leftInputDown = left
            rightInputDown = right
            sprintInputDown = sprint
        }
        if (throttling && !level().isClientSide && tickCount % 20 == 0)
            entityData.set(fuelKey,(liters - rpm / 50000f).coerceAtLeast(0f))
    }

    // Use the velocity fed to collision resolution, after SBW has applied its engine and movement updates.
    fun limitMovement(movement: Vec3): Vec3 = with(vehicle) {
        if (tickCount != driveTick) return movement
        val speed = movement.horizontalDistance()
        val limited = if (speed > speedLimit) {
            val scale = speedLimit / speed
            movement.multiply(scale, 1.0, scale)
        } else {
            movement
        }
        if (!FMLEnvironment.production && !level().isClientSide) {
            val start = position()
            if (speedLimit.isFinite() && tickCount % 20 == 0 && previousMoveTick == tickCount - 1) {
                LOGGER.info(
                    "Vehicle drive {} gear {}: last displacement {} km/h, requested {} km/h, applied {} km/h",
                    type, gearIndex,
                    start.subtract(previousMoveStart).horizontalDistance() * KMH_PER_BLOCK_PER_TICK,
                    speed * KMH_PER_BLOCK_PER_TICK, limited.horizontalDistance() * KMH_PER_BLOCK_PER_TICK
                )
            }
            previousMoveStart = start
            previousMoveTick = tickCount
        }
        if (limited !== movement) deltaMovement = limited
        return limited
    }

    fun save(tag: CompoundTag) {
        tag.putInt("Selector",selector)
        tag.putInt("DriveGear",gearIndex)
        tag.putFloat("Liters",liters)
    }

    fun load(tag: CompoundTag) {
        val position = tag.getInt("Selector").takeIf { tag.contains("Selector") && it in 0..4 } ?: 2
        vehicle.entityData.set(selectorKey,position)
        vehicle.entityData.set(gearKey,selectedGear(position,tag.getInt("DriveGear")))
        vehicle.entityData.set(fuelKey,if (tag.contains("Liters")) tag.getFloat("Liters").coerceIn(0f,60f) else 60f)
        remaining = 0
        vehicle.entityData.set(ratioKey,0f)
    }
}
