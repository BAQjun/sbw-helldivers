package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.client.C4Visual
import com.example.sbwhelldiver.item.C4Loadout
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.fml.DistExecutor
import net.minecraftforge.network.NetworkEvent
import net.minecraftforge.network.PacketDistributor
import java.util.function.Supplier

internal data class C4ActionPacket(
    val detonate: Boolean,
    val throwTicks: Int = C4Loadout.Action.THROW.ticks,
    val recoverTicks: Int = C4Loadout.Action.RECOVER.ticks,
    val reloadTicks: Int = C4Loadout.Action.RELOAD.ticks
) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeBoolean(detonate)
        if (!detonate) {
            buf.writeByte(throwTicks)
            buf.writeByte(recoverTicks)
            buf.writeByte(reloadTicks)
        }
    }

    companion object {
        fun decode(buf: FriendlyByteBuf): C4ActionPacket {
            if (buf.readBoolean()) return C4ActionPacket(true)
            return C4ActionPacket(false, buf.readUnsignedByte().toInt(),
                buf.readUnsignedByte().toInt(), buf.readUnsignedByte().toInt())
        }
        fun handle(message: C4ActionPacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork { context.sender?.let { C4Loadout.action(it, message) } }
            context.packetHandled = true
        }
    }
}

internal data class C4StatePacket(
    val slot: Int, val chamber: Int, val reserve: Int, val animation: Int, val duration: Int = 0
) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeByte(slot)
        buf.writeByte(chamber)
        buf.writeByte(reserve)
        buf.writeByte(animation)
        buf.writeByte(duration)
    }

    fun send(player: ServerPlayer) {
        BeaconNetwork.CHANNEL.send(PacketDistributor.PLAYER.with { player }, this)
    }

    companion object {
        const val AMMO_ONLY = -2

        fun decode(buf: FriendlyByteBuf) =
            C4StatePacket(buf.readByte().toInt(), buf.readByte().toInt(), buf.readByte().toInt(),
                buf.readByte().toInt(), buf.readUnsignedByte().toInt())

        fun handle(message: C4StatePacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT) { Runnable { C4Visual.receive(message) } }
            }
            context.packetHandled = true
        }
    }
}

internal data class C4RackStatePacket(val playerId: Int, val count: Int) {
    fun encode(buf: FriendlyByteBuf) {
        buf.writeVarInt(playerId)
        buf.writeByte(count)
    }

    fun sendTo(player: ServerPlayer) {
        BeaconNetwork.CHANNEL.send(PacketDistributor.PLAYER.with { player }, this)
    }

    fun broadcast(player: ServerPlayer) {
        BeaconNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with { player }, this)
    }

    companion object {
        const val FROM_STACK = -1

        fun decode(buf: FriendlyByteBuf) = C4RackStatePacket(buf.readVarInt(), buf.readByte().toInt())

        fun handle(message: C4RackStatePacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT) { Runnable { C4Visual.receiveRackState(message) } }
            }
            context.packetHandled = true
        }
    }
}
