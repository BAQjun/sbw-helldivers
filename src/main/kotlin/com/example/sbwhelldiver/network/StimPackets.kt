package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.client.StimVisual
import com.example.sbwhelldiver.item.StimContainer
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.neoforged.api.distmarker.Dist
import com.example.sbwhelldiver.platform.ClientDispatch
import net.neoforged.neoforge.network.handling.IPayloadContext

internal data class StimRequest(val duration: Int, val contact: Int) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeByte(duration)
        buf.writeByte(contact)
    }
    companion object {
        fun decode(buf: FriendlyByteBuf) = StimRequest(buf.readUnsignedByte().toInt(), buf.readUnsignedByte().toInt())
        fun handle(message: StimRequest, context: IPayloadContext) {
            context.enqueueWork { context.sender?.let { StimContainer.inject(it, message.duration, message.contact) } }
        }
    }
}

internal data class StimAnimation(val duration: Int) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeByte(duration)
    }

    fun send(player: ServerPlayer) {
        BeaconNetwork.CHANNEL.send(PacketTargets.PLAYER.with { player }, this)
    }

    companion object {
        fun decode(buf: FriendlyByteBuf) = StimAnimation(buf.readUnsignedByte().toInt())
        fun handle(message: StimAnimation, context: IPayloadContext) {
            context.enqueueWork {
                ClientDispatch.unsafeRunWhenOn(Dist.CLIENT) { Runnable { StimVisual.play(message.duration) } }
            }
        }
    }
}
