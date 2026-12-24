package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.client.StimVisual
import com.example.sbwhelldiver.item.StimContainer
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.fml.DistExecutor
import net.minecraftforge.network.NetworkEvent
import net.minecraftforge.network.PacketDistributor
import java.util.function.Supplier

internal data class StimRequest(val duration: Int, val contact: Int) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeByte(duration)
        buf.writeByte(contact)
    }
    companion object {
        fun decode(buf: FriendlyByteBuf) = StimRequest(buf.readUnsignedByte().toInt(), buf.readUnsignedByte().toInt())
        fun handle(message: StimRequest, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork { context.sender?.let { StimContainer.inject(it, message.duration, message.contact) } }
            context.packetHandled = true
        }
    }
}

internal data class StimAnimation(val duration: Int) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeByte(duration)
    }

    fun send(player: ServerPlayer) {
        BeaconNetwork.CHANNEL.send(PacketDistributor.PLAYER.with { player }, this)
    }

    companion object {
        fun decode(buf: FriendlyByteBuf) = StimAnimation(buf.readUnsignedByte().toInt())
        fun handle(message: StimAnimation, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT) { Runnable { StimVisual.play(message.duration) } }
            }
            context.packetHandled = true
        }
    }
}
