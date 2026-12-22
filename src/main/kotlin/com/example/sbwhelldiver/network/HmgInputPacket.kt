package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.entity.HmgEmplacementEntity
import com.example.sbwhelldiver.entity.FrvEntity
import net.minecraft.network.FriendlyByteBuf
import net.minecraftforge.network.NetworkEvent
import java.util.function.Supplier

/**
 * Only the passenger may command the mount. The FRV uses [aimPoint] for a vehicle-relative
 * aim direction. The zero vector indicates a client that supplies only world angles.
 */
data class HmgInputPacket(val entityId: Int,val yaw: Float,val pitch: Float,val fire: Boolean,val aimPoint:net.minecraft.world.phys.Vec3,
                          val changeRate: Boolean = false, val optic: Boolean = false, val stomp: Boolean = false) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeVarInt(entityId)
        buf.writeFloat(yaw)
        buf.writeFloat(pitch)
        buf.writeBoolean(fire)
        buf.writeDouble(aimPoint.x)
        buf.writeDouble(aimPoint.y)
        buf.writeDouble(aimPoint.z)
        val flags = (if (changeRate) 1 else 0) or (if (optic) 2 else 0) or (if (stomp) 4 else 0)
        if (flags != 0) buf.writeByte(flags)
    }
    companion object {
        fun decode(buf: FriendlyByteBuf): HmgInputPacket {
            val id = buf.readVarInt()
            val yaw = buf.readFloat()
            val pitch = buf.readFloat()
            val fire = buf.readBoolean()
            val point = net.minecraft.world.phys.Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
            val flags = if (buf.isReadable) buf.readUnsignedByte().toInt() else 0
            return HmgInputPacket(id, yaw, pitch, fire, point, flags and 1 != 0, flags and 2 != 0, flags and 4 != 0)
        }
        fun handle(packet: HmgInputPacket,supplier: Supplier<NetworkEvent.Context>) {
            val ctx=supplier.get();ctx.enqueueWork {
                val player=ctx.sender ?: return@enqueueWork
                val mount = player.vehicle ?: return@enqueueWork
                if (mount.id != packet.entityId) return@enqueueWork
                when (mount) {
                    is com.example.sbwhelldiver.entity.BastionEntity -> mount.controls(player, packet.fire, packet.optic, packet.changeRate)
                    // Patriot uses the otherwise unused rate flag for the right-shoulder sight.
                    is com.example.sbwhelldiver.entity.PatriotEntity -> mount.controls(player, packet.fire, packet.optic, packet.changeRate, packet.stomp)
                    is HmgEmplacementEntity -> mount.acceptInput(player,packet.yaw,packet.pitch,packet.fire,packet.aimPoint)
                    is FrvEntity -> if (mount.getNthEntity(0) === player && player.isAlive && !player.isSpectator) {
                        mount.drive.select(packet.changeRate,packet.optic)
                    } else mount.acceptGunInput(player, packet.yaw, packet.pitch, packet.aimPoint, packet.changeRate, packet.optic, packet.fire)
                }
            };ctx.packetHandled=true
        }
    }
}
