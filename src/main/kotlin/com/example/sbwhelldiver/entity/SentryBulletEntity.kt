package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.minecraftforge.entity.IEntityAdditionalSpawnData
import net.minecraftforge.network.NetworkHooks

/** Vanilla spawn packets clip each velocity component to 3.9, corrupting fast tracer angles. */
class SentryBulletEntity(type: EntityType<out ProjectileEntity>, level: Level) :
    ProjectileEntity(type, level), IEntityAdditionalSpawnData {
    private var flightGravity = 0.05f
    private var receivedFullMotion = false
    // Separate from damage attribution: the owner is still the player.
    // Exclude only the launch hull from swept direct hits, even after the operator dismounts.
    override fun getHitResult(entity: net.minecraft.world.entity.Entity, startVec: net.minecraft.world.phys.Vec3,
                              endVec: net.minecraft.world.phys.Vec3): com.atsuishio.superbwarfare.world.phys.EntityResult? {
        if (emitterId != -1 && entity.id == emitterId) return null
        return super.getHitResult(entity, startVec, endVec)
    }

    var emitterId = -1
    // Snapshot the decoded spawn packet so diagnostics do not confuse a later gravity tick with clipping.
    internal var initialSpawnMotion: Vec3? = null
        private set
    var launchPosition = Vec3.ZERO
        private set

    override fun shoot(x: Double, y: Double, z: Double, velocity: Float, inaccuracy: Float) {
        launchPosition = position()
        super.shoot(x,y,z,velocity,inaccuracy)
    }

    override fun setCustomGravity(gravity: Float) {
        flightGravity = gravity
        super.setCustomGravity(gravity)
    }

    override fun getAddEntityPacket(): Packet<ClientGamePacketListener> = NetworkHooks.getEntitySpawningPacket(this)

    override fun writeSpawnData(buffer: FriendlyByteBuf) {
        buffer.writeDouble(launchPosition.x)
        buffer.writeDouble(launchPosition.y)
        buffer.writeDouble(launchPosition.z)
        val motion = deltaMovement
        buffer.writeDouble(motion.x)
        buffer.writeDouble(motion.y)
        buffer.writeDouble(motion.z)
        buffer.writeFloat(flightGravity)
        buffer.writeInt(owner?.id ?: 0)
        buffer.writeInt(emitterId)
    }

    override fun readSpawnData(buffer: FriendlyByteBuf) {
        launchPosition = Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble())
        deltaMovement = Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble())
        initialSpawnMotion = deltaMovement
        receivedFullMotion = true
        setCustomGravity(buffer.readFloat())
        owner = level().getEntity(buffer.readInt())
        emitterId = buffer.readInt()
        updateHeading()
    }

    override fun lerpMotion(x: Double, y: Double, z: Double) {
        // Tracking sends a vanilla velocity packet immediately after the Forge spawn packet.
        // It is clipped again; preserve full motion until SBW's precise motion sync takes over.
        if (level().isClientSide && receivedFullMotion &&
            (kotlin.math.abs(x) == 3.9 || kotlin.math.abs(y) == 3.9 || kotlin.math.abs(z) == 3.9)) return
        super.lerpMotion(x,y,z)
    }
}
