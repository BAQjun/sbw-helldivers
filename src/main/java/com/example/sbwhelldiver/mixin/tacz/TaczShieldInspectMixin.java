package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.TaczShieldInspect;
import com.tacz.guns.client.gameplay.LocalPlayerInspect;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerInspect", remap = false)
public abstract class TaczShieldInspectMixin {
    @Shadow @Final private LocalPlayer player;

    @Inject(method = "inspect", at = @At("HEAD"), cancellable = true)
    private void helldivers$prepareShield(CallbackInfo ci) {
        if (TaczShieldInspect.defer(player, (LocalPlayerInspect) (Object) this)) ci.cancel();
    }

    @Inject(method = "inspect", at = @At("RETURN"))
    private void helldivers$followInspection(CallbackInfo ci) {
        TaczShieldInspect.started(player);
    }
}
