package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.network.message.send.FireKeyMessage;
import com.atsuishio.superbwarfare.network.message.send.LaserShootMessage;
import com.atsuishio.superbwarfare.network.message.send.MeleeAttackMessage;
import com.atsuishio.superbwarfare.network.message.send.ShootMessage;
import com.example.sbwhelldiver.entity.FrvEntity;
import java.util.function.Supplier;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = {FireKeyMessage.class, LaserShootMessage.class, MeleeAttackMessage.class,
    ShootMessage.class}, remap = false)
abstract class FrvDriverGunPacketMixin {
    @Inject(method = "handler", at = @At("HEAD"), cancellable = true)
    private void helldivers$restrictHandheldPackets(Supplier<NetworkEvent.Context> context, CallbackInfo ci) {
        if (FrvEntity.blocksHeldItems(context.get().getSender())) ci.cancel();
    }
}
