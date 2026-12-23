package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.client.TorcherVisual
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.fml.DistExecutor
import net.minecraftforge.network.NetworkEvent
import net.minecraftforge.network.PacketDistributor
import java.util.function.Supplier

internal data class TorcherPacket(val entityId: Int, val direction: Vec3) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeVarInt(entityId)
        buf.writeFloat(direction.x.toFloat())
        buf.writeFloat(direction.y.toFloat())
        buf.writeFloat(direction.z.toFloat())
    }

    companion object {
        fun decode(buf: FriendlyByteBuf) = TorcherPacket(buf.readVarInt(), Vec3(buf.readFloat().toDouble(), buf.readFloat().toDouble(), buf.readFloat().toDouble()))

        fun handle(message: TorcherPacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT) {
                    Runnable { TorcherVisual.receive(message) }
                }
            }
            context.packetHandled = true
        }

        fun send(player: LivingEntity, direction: Vec3) {
            BeaconNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with { player }, TorcherPacket(player.id, direction))
        }
    }
}
