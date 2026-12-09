package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.client.HellbombBlastVisual
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import com.example.sbwhelldiver.platform.ClientDispatch
import net.neoforged.api.distmarker.Dist
import net.neoforged.neoforge.network.handling.IPayloadContext

internal data class HellbombBlastPacket(val origin: Vec3, val groundY: Double, val variant: Variant) {
    enum class Variant(val viewDistance: Double = 160.0) {
        FIXED_HELLBOMB, PORTABLE_HELLBOMB, EAGLE_500KG, SOLO_SILO,
        C4(96.0), CANNON_IMPACT(96.0), MORTAR_IMPACT(112.0), BOMB_IMPACT(128.0), NAPALM_IMPACT(128.0)
    }

    fun encode(buf: FriendlyByteBuf) {
        buf.writeDouble(origin.x)
        buf.writeDouble(origin.y)
        buf.writeDouble(origin.z)
        buf.writeDouble(groundY)
        buf.writeByte(variant.ordinal)
    }

    fun send(level: ServerLevel) {
        val distanceSquared = variant.viewDistance * variant.viewDistance
        for (viewer in level.players()) {
            if (viewer.distanceToSqr(origin) <= distanceSquared) {
                BeaconNetwork.CHANNEL.send(PacketTargets.PLAYER.with { viewer }, this)
            }
        }
    }

    companion object {
        fun decode(buf: FriendlyByteBuf) =
            HellbombBlastPacket(Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readDouble(), Variant.entries[buf.readUnsignedByte().toInt()])

        fun handle(message: HellbombBlastPacket, context: IPayloadContext) {
            context.enqueueWork {
                ClientDispatch.unsafeRunWhenOn(Dist.CLIENT) { Runnable { HellbombBlastVisual.receive(message) } }
            }
        }
    }
}
