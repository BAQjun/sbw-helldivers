package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.TaczShieldBash;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.client.gameplay.LocalPlayerMelee;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.network.message.ClientMessagePlayerMelee;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerMelee", remap = false)
public abstract class TaczShieldBashMixin {
    @Shadow @Final private LocalPlayer player;

    @WrapOperation(method = {"doMuzzleMelee", "doStockMelee", "doPushMelee"}, at = @At(value = "INVOKE",
        target = "Lcom/tacz/guns/client/gameplay/LocalPlayerMelee;prepareMelee()Z"))
    private boolean helldivers$shieldBash(LocalPlayerMelee melee, Operation<Boolean> prepare, GunDisplayInstance display) {
        if (!prepare.call(melee)) return false;
        if (!TaczShieldBash.startLocal(player)) return true;

        // Keep TaCZ's server-side melee rules and suppress the gun's first-person melee animation.
        SoundPlayManager.playMeleePushSound(player, display);
        PacketDistributor.sendToServer(ClientMessagePlayerMelee.INSTANCE);
        return false;
    }
}
