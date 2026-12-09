package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.config.BlockDamageMode
import com.example.sbwhelldiver.config.HelldiversConfig
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraftforge.network.NetworkEvent
import net.minecraftforge.network.PacketDistributor
import java.util.function.Supplier

/** The server owns this world setting; ordinary clients can only read it. */
object ExplosionBlockDamageSettings {
    fun canEdit(player:ServerPlayer)=player.hasPermissions(2) || player.server.isSingleplayerOwner(player.gameProfile)
    fun update(player:ServerPlayer,mode:BlockDamageMode):Boolean {
        if(!canEdit(player))return false
        HelldiversConfig.setBlockDamageMode(mode)
        HelldiversConfig.SPEC.save()
        return true
    }
}

data class ExplosionBlockDamageRequestPacket(val mode:BlockDamageMode?) {
    fun encode(b:FriendlyByteBuf){b.writeBoolean(mode!=null);mode?.let{b.writeEnum(it)}}
    companion object {
        fun decode(b:FriendlyByteBuf)=ExplosionBlockDamageRequestPacket(if(b.readBoolean())b.readEnum(BlockDamageMode::class.java) else null)
        fun handle(p:ExplosionBlockDamageRequestPacket,s:Supplier<NetworkEvent.Context>){
            val c=s.get()
            c.enqueueWork {
                c.sender?.let { player ->
                    val changed=p.mode?.let{ExplosionBlockDamageSettings.update(player,it)}==true
                    val players=if(changed)player.server.playerList.players else listOf(player)
                    for(recipient in players)BeaconNetwork.CHANNEL.send(PacketDistributor.PLAYER.with{recipient},
                        ExplosionBlockDamageStatePacket(HelldiversConfig.blockDamageMode(),ExplosionBlockDamageSettings.canEdit(recipient)))
                }
            }
            c.packetHandled=true
        }
    }
}

data class ExplosionBlockDamageStatePacket(val mode:BlockDamageMode,val editable:Boolean) {
    fun encode(b:FriendlyByteBuf){b.writeEnum(mode);b.writeBoolean(editable)}
    companion object {
        fun decode(b:FriendlyByteBuf)=ExplosionBlockDamageStatePacket(b.readEnum(BlockDamageMode::class.java),b.readBoolean())
        fun handle(p:ExplosionBlockDamageStatePacket,s:Supplier<NetworkEvent.Context>){val c=s.get();c.enqueueWork{
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT){Runnable{
                if(HelldiversConfig.SPEC.isLoaded)HelldiversConfig.setBlockDamageMode(p.mode)
                (net.minecraft.client.Minecraft.getInstance().screen as? com.example.sbwhelldiver.client.HelldiversConfigScreen)?.explosionBlockDamageReceived(p.mode,p.editable)
            }}
        };c.packetHandled=true}
    }
}
