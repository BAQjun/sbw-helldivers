package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.client.TorcherVisual
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3
import com.example.sbwhelldiver.platform.ClientDispatch
import net.neoforged.api.distmarker.Dist
import net.neoforged.neoforge.network.handling.IPayloadContext

internal data class TorcherPacket(val entityId: Int, val direction: Vec3) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeVarInt(entityId)
        buf.writeFloat(direction.x.toFloat())
        buf.writeFloat(direction.y.toFloat())
        buf.writeFloat(direction.z.toFloat())
    }

    companion object {
        fun decode(buf: FriendlyByteBuf) = TorcherPacket(buf.readVarInt(), Vec3(buf.readFloat().toDouble(), buf.readFloat().toDouble(), buf.readFloat().toDouble()))

        fun handle(message: TorcherPacket, context: IPayloadContext) {
            context.enqueueWork {
                ClientDispatch.unsafeRunWhenOn(Dist.CLIENT) {
                    Runnable { TorcherVisual.receive(message) }
                }
            }
        }

        fun send(player: LivingEntity, direction: Vec3) {
            BeaconNetwork.CHANNEL.send(PacketTargets.TRACKING_ENTITY_AND_SELF.with { player }, TorcherPacket(player.id, direction))
        }
    }
}
