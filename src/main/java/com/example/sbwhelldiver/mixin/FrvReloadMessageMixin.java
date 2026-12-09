package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.network.message.send.ReloadMessage;
import com.example.sbwhelldiver.entity.FrvEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ReloadMessage.class, remap = false)
abstract class FrvReloadMessageMixin {
    @Inject(method = "handler", at = @At("HEAD"), cancellable = true)
    private void sbwHelldiver$reloadMountedGun(Supplier<NetworkEvent.Context> context, CallbackInfo callback) {
        ServerPlayer player = context.get().getSender();
        if (FrvEntity.isDriving(player)) {
            callback.cancel();
            return;
        }
        if (player != null &&
            player.getVehicle() instanceof FrvEntity vehicle && vehicle.isGunner(player)) {
            vehicle.requestGunReload(player);
            callback.cancel();
        }
    }
}
