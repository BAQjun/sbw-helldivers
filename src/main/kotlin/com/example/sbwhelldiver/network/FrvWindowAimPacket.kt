package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.entity.FrvEntity
import net.minecraft.network.FriendlyByteBuf
import net.minecraftforge.network.NetworkEvent
import java.util.function.Supplier

internal data class FrvWindowAimPacket(val vehicleId: Int, val aiming: Boolean) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeVarInt(vehicleId)
        buf.writeBoolean(aiming)
    }

    companion object {
        fun decode(buf: FriendlyByteBuf) = FrvWindowAimPacket(buf.readVarInt(), buf.readBoolean())

        fun handle(message: FrvWindowAimPacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                val player = context.sender ?: return@enqueueWork
                (player.vehicle as? com.example.sbwhelldiver.entity.BastionEntity)?.takeIf { it.id == message.vehicleId }?.hatchInput(player, message.aiming)
                val frv = player.vehicle as? FrvEntity ?: return@enqueueWork
                if (frv.id == message.vehicleId) frv.setWindowAimInput(player, message.aiming)
            }
            context.packetHandled = true
        }
    }
}
