package com.example.sbwhelldiver.network

import com.example.sbwhelldiver.config.BlockDamageMode
import com.example.sbwhelldiver.config.HelldiversConfig
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.handling.IPayloadContext
import com.example.sbwhelldiver.network.PacketTargets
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
    fun encode(b:RegistryFriendlyByteBuf){b.writeBoolean(mode!=null);mode?.let{b.writeEnum(it)}}
    companion object {
        fun decode(b:RegistryFriendlyByteBuf)=ExplosionBlockDamageRequestPacket(if(b.readBoolean())b.readEnum(BlockDamageMode::class.java) else null)
        fun handle(p:ExplosionBlockDamageRequestPacket,s:IPayloadContext){
            val c=s
            c.enqueueWork {
                c.sender?.let { player ->
                    val changed=p.mode?.let{ExplosionBlockDamageSettings.update(player,it)}==true
                    val players=if(changed)player.server.playerList.players else listOf(player)
                    for(recipient in players)BeaconNetwork.CHANNEL.send(PacketTargets.PLAYER.with{recipient},
                        ExplosionBlockDamageStatePacket(HelldiversConfig.blockDamageMode(),ExplosionBlockDamageSettings.canEdit(recipient)))
                }
            }

        }
    }
}

data class ExplosionBlockDamageStatePacket(val mode:BlockDamageMode,val editable:Boolean) {
    fun encode(b:RegistryFriendlyByteBuf){b.writeEnum(mode);b.writeBoolean(editable)}
    companion object {
        fun decode(b:RegistryFriendlyByteBuf)=ExplosionBlockDamageStatePacket(b.readEnum(BlockDamageMode::class.java),b.readBoolean())
        fun handle(p:ExplosionBlockDamageStatePacket,s:IPayloadContext){val c=s;c.enqueueWork{
            com.example.sbwhelldiver.platform.ClientDispatch.unsafeRunWhenOn(net.neoforged.api.distmarker.Dist.CLIENT){Runnable{
                if(HelldiversConfig.SPEC.isLoaded)HelldiversConfig.setBlockDamageMode(p.mode)
                (net.minecraft.client.Minecraft.getInstance().screen as? com.example.sbwhelldiver.client.HelldiversConfigScreen)?.explosionBlockDamageReceived(p.mode,p.editable)
            }}
        };}
    }
}
