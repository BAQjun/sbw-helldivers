package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.stratagem.BeaconInput
import com.example.sbwhelldiver.item.BeaconItem
import com.example.sbwhelldiver.item.BeaconQuickSlot
import com.example.sbwhelldiver.item.ItemSource
import com.example.sbwhelldiver.item.UtilitySlot
import com.example.sbwhelldiver.survival.SampleContainerItem
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraftforge.network.NetworkDirection
import net.minecraftforge.network.NetworkEvent
import net.minecraftforge.network.NetworkRegistry
import java.util.Optional
import java.util.UUID
import java.util.function.Supplier

data class BeaconKeyPacket(val hand: InteractionHand, val identity: UUID, val direction: Int) {
    fun encode(buffer: FriendlyByteBuf) { buffer.writeEnum(hand); buffer.writeUUID(identity); buffer.writeByte(direction) }
    companion object {
        fun decode(buffer: FriendlyByteBuf) = BeaconKeyPacket(buffer.readEnum(InteractionHand::class.java), buffer.readUUID(), buffer.readByte().toInt())
        fun handle(message: BeaconKeyPacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork { context.sender?.let { BeaconInput.accept(it, message.hand, message.identity, message.direction) } }
            context.packetHandled = true
        }
    }
}

data class BeaconThrowPacket(val hand: InteractionHand, val identity: UUID) {
    fun encode(buffer: FriendlyByteBuf) { buffer.writeEnum(hand); buffer.writeUUID(identity) }
    companion object {
        fun decode(buffer: FriendlyByteBuf) = BeaconThrowPacket(buffer.readEnum(InteractionHand::class.java), buffer.readUUID())
        fun handle(message: BeaconThrowPacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork { context.sender?.let { player ->
                (player.getItemInHand(message.hand).item as? BeaconItem)?.throwActivated(player, message.hand, message.identity)
            } }
            context.packetHandled = true
        }
    }
}

data class BeaconQuickSlotPacket(val slot: Int) {
    fun encode(buffer: FriendlyByteBuf) { buffer.writeByte(slot) }

    companion object {
        fun decode(buffer: FriendlyByteBuf) = BeaconQuickSlotPacket(buffer.readByte().toInt())

        fun handle(message: BeaconQuickSlotPacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                val player = context.sender ?: return@enqueueWork
                if (message.slot == -1) BeaconQuickSlot.deselect(player) else BeaconQuickSlot.select(player, message.slot)
            }
            context.packetHandled = true
        }
    }
}

data class BeaconSlotStatePacket(val slot: Int) {
    fun encode(buffer: FriendlyByteBuf) { buffer.writeByte(slot) }

    companion object {
        fun decode(buffer: FriendlyByteBuf) = BeaconSlotStatePacket(buffer.readByte().toInt())

        fun handle(message: BeaconSlotStatePacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT) {
                    Runnable { com.example.sbwhelldiver.client.StratagemClient.updateBeaconSlot(message.slot) }
                }
            }
            context.packetHandled = true
        }
    }
}

object OpenSampleContainerPacket {
    fun handle(supplier: Supplier<NetworkEvent.Context>) {
        val context = supplier.get()
        context.enqueueWork {
            val player = context.sender ?: return@enqueueWork
            if (!player.isAlive || player.isSpectator || player.containerMenu !== player.inventoryMenu) return@enqueueWork
            val stack = UtilitySlot.SAMPLES.equipped(player) ?: return@enqueueWork
            (stack.item as SampleContainerItem).open(player, ItemSource.CURIO)
        }
        context.packetHandled = true
    }
}

/** Owner-only result; exactly four slots retain their original order. */
data class BeaconFailurePacket(val stratagemId: String, val loadoutIds: List<String>) {
    fun encode(buffer: FriendlyByteBuf) {
        buffer.writeUtf(stratagemId, 64)
        repeat(4) { buffer.writeUtf(loadoutIds.getOrNull(it) ?: "", 64) }
    }
    companion object {
        fun decode(buffer: FriendlyByteBuf) = BeaconFailurePacket(buffer.readUtf(64), List(4) { buffer.readUtf(64) })
        fun handle(message: BeaconFailurePacket, supplier: Supplier<NetworkEvent.Context>) {
            val context = supplier.get()
            context.enqueueWork {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT) {
                    Runnable { com.example.sbwhelldiver.client.StratagemClient.deploymentFailed(message.stratagemId, message.loadoutIds) }
                }
            }
            context.packetHandled = true
        }
    }
}

object BeaconNetwork {
    val CHANNEL = NetworkRegistry.newSimpleChannel(ResourceLocation(MOD_ID, "beacon"), { "22" }, { it == "22" }, { it == "22" })
    fun register() {
        CHANNEL.registerMessage(44, FrvWindowAimPacket::class.java, FrvWindowAimPacket::encode,
            FrvWindowAimPacket::decode, FrvWindowAimPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(43, SiloFirePacket::class.java, SiloFirePacket::encode,
            SiloFirePacket::decode, SiloFirePacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(48, StimRequest::class.java, StimRequest::encode,
            StimRequest::decode, StimRequest::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(49, StimAnimation::class.java, StimAnimation::encode,
            StimAnimation::decode, StimAnimation::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(40, C4ActionPacket::class.java, C4ActionPacket::encode,
            C4ActionPacket::decode, C4ActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(41, C4StatePacket::class.java, C4StatePacket::encode,
            C4StatePacket::decode, C4StatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(42, C4RackStatePacket::class.java, C4RackStatePacket::encode,
            C4RackStatePacket::decode, C4RackStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(34, JumpPackThrustPacket::class.java, JumpPackThrustPacket::encode,
            JumpPackThrustPacket::decode, JumpPackThrustPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(47, TorcherPacket::class.java, TorcherPacket::encode,
            TorcherPacket::decode, TorcherPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(35, HoverPackInputPacket::class.java, HoverPackInputPacket::encode,
            HoverPackInputPacket::decode, HoverPackInputPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(36, HoverPackStatePacket::class.java, HoverPackStatePacket::encode,
            HoverPackStatePacket::decode, HoverPackStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(39, HellbombBlastPacket::class.java, HellbombBlastPacket::encode,
            HellbombBlastPacket::decode, HellbombBlastPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(38, WarpPackBurstPacket::class.java, WarpPackBurstPacket::encode,
            WarpPackBurstPacket::decode, WarpPackBurstPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(30, OpenSampleContainerPacket::class.java, { _, _ -> }, { OpenSampleContainerPacket },
            { _, context -> OpenSampleContainerPacket.handle(context) }, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(31, BeaconQuickSlotPacket::class.java, BeaconQuickSlotPacket::encode,
            BeaconQuickSlotPacket::decode, BeaconQuickSlotPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(32, BeaconSlotStatePacket::class.java, BeaconSlotStatePacket::encode,
            BeaconSlotStatePacket::decode, BeaconSlotStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(29, BackpackInteractPacket::class.java, BackpackInteractPacket::encode,
            BackpackInteractPacket::decode, BackpackInteractPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(28,TacticalTerminalResultPacket::class.java,{p,b->p.encode(b)},TacticalTerminalResultPacket::decode,TacticalTerminalResultPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(26,TacticalTerminalOpenPacket::class.java,{p,b->p.encode(b)},TacticalTerminalOpenPacket::decode,TacticalTerminalOpenPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(27,TacticalTerminalActionPacket::class.java,{p,b->p.encode(b)},TacticalTerminalActionPacket::decode,TacticalTerminalActionPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(24,EquipmentTerminalInputPacket::class.java,{p,b->p.encode(b)},EquipmentTerminalInputPacket::decode,EquipmentTerminalInputPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(25,EquipmentTerminalStatePacket::class.java,{p,b->p.encode(b)},EquipmentTerminalStatePacket::decode,EquipmentTerminalStatePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(21,ExplosionBlockDamageRequestPacket::class.java,{p,b->p.encode(b)},ExplosionBlockDamageRequestPacket::decode,ExplosionBlockDamageRequestPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(22,ExplosionBlockDamageStatePacket::class.java,{p,b->p.encode(b)},ExplosionBlockDamageStatePacket::decode,ExplosionBlockDamageStatePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(19,InfiniteAmmoRequestPacket::class.java,{p,b->p.encode(b)},InfiniteAmmoRequestPacket::decode,InfiniteAmmoRequestPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(20,InfiniteAmmoStatePacket::class.java,{p,b->p.encode(b)},InfiniteAmmoStatePacket::decode,InfiniteAmmoStatePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(45,AmmoBoxOnlyRequestPacket::class.java,{p,b->p.encode(b)},AmmoBoxOnlyRequestPacket::decode,AmmoBoxOnlyRequestPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(46,AmmoBoxOnlyStatePacket::class.java,{p,b->p.encode(b)},AmmoBoxOnlyStatePacket::decode,AmmoBoxOnlyStatePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(18,DestroyerFirePacket::class.java,{p,b->p.encode(b)},DestroyerFirePacket::decode,DestroyerFirePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(17,DestroyerWarpPacket::class.java,{p,b->p.encode(b)},DestroyerWarpPacket::decode,DestroyerWarpPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(15,AutoRetractRequestPacket::class.java,{p,b->p.encode(b)},AutoRetractRequestPacket::decode,AutoRetractRequestPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(16,AutoRetractStatePacket::class.java,{p,b->p.encode(b)},AutoRetractStatePacket::decode,AutoRetractStatePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(13,DestroyerSnapshotPacket::class.java,{p,b->p.encode(b)},DestroyerSnapshotPacket::decode,DestroyerSnapshotPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(14,DestroyerMenuPacket::class.java,{p,b->p.encode(b)},DestroyerMenuPacket::decode,DestroyerMenuPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(12,CooldownSnapshotPacket::class.java,{p,b->p.encode(b)},CooldownSnapshotPacket::decode,CooldownSnapshotPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(11,DropSteerPacket::class.java,{p,b->p.encode(b)},DropSteerPacket::decode,DropSteerPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(8,DropPreparePacket::class.java,{p,b->p.encode(b)},DropPreparePacket::decode,DropPreparePacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(9,DropReadyPacket::class.java,{p,b->p.encode(b)},DropReadyPacket::decode,DropReadyPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(10,DropCancelPacket::class.java,{p,b->p.encode(b)},DropCancelPacket::decode,DropCancelPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(7,MarkEnabledPacket::class.java,{p,b->p.encode(b)},MarkEnabledPacket::decode,MarkEnabledPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(6,MarkFeedbackPacket::class.java,{p,b->p.encode(b)},MarkFeedbackPacket::decode,MarkFeedbackPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(4,MarkRequestPacket::class.java,{p,b->p.encode(b)},MarkRequestPacket::decode,MarkRequestPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(5,MarkSnapshotPacket::class.java,{p,b->p.encode(b)},MarkSnapshotPacket::decode,MarkSnapshotPacket::handle,Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        CHANNEL.registerMessage(3,HmgInputPacket::class.java,{ packet,buf -> packet.encode(buf) },HmgInputPacket::decode,
            HmgInputPacket::handle,Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(0, BeaconKeyPacket::class.java, { packet, buf -> packet.encode(buf) }, BeaconKeyPacket::decode,
            BeaconKeyPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(1, BeaconThrowPacket::class.java, { packet, buf -> packet.encode(buf) }, BeaconThrowPacket::decode,
            BeaconThrowPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER))
        CHANNEL.registerMessage(2, BeaconFailurePacket::class.java, { packet, buf -> packet.encode(buf) }, BeaconFailurePacket::decode,
            BeaconFailurePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT))
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener<net.minecraftforge.event.TickEvent.PlayerTickEvent> {
            if (it.phase == net.minecraftforge.event.TickEvent.Phase.START && it.player is net.minecraft.server.level.ServerPlayer)
                BeaconInput.observeHands(it.player as net.minecraft.server.level.ServerPlayer)
        }
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener<net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent> {
            BeaconInput.logout(it.entity.uuid)
        }
    }
}
