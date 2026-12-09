package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.item.SiloDesignatorItem
import net.minecraft.network.FriendlyByteBuf
import net.minecraftforge.network.NetworkEvent
import java.util.function.Supplier

internal data class SiloFirePacket(val pressed: Boolean) {
    fun encode(buffer: FriendlyByteBuf) { buffer.writeBoolean(pressed) }

    companion object {
        fun decode(buffer: FriendlyByteBuf) = SiloFirePacket(buffer.readBoolean())
        fun handle(packet: SiloFirePacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            if (!packet.pressed) context.enqueueWork { context.sender?.let(SiloDesignatorItem::stopGuiding) }
            context.packetHandled = true
        }
    }
}

