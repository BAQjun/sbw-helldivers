package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.data.gun.GunData;
import com.example.sbwhelldiver.item.C4Remote;
import com.example.sbwhelldiver.item.SiloDesignatorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GunData.class, remap = false)
abstract class C4GunDataMixin {
    @Inject(method = "startReload", at = @At("HEAD"), cancellable = true)
    private void helldivers$useBackpackReload(CallbackInfo callback) {
        Item item = ((GunData) (Object) this).item;
        if (item instanceof C4Remote || item instanceof SiloDesignatorItem) callback.cancel();
    }

    @Inject(method = "hasInfiniteBackupAmmo", at = @At("HEAD"), cancellable = true)
    private void helldivers$finiteCharges(Entity shooter, CallbackInfoReturnable<Boolean> callback) {
        Item item = ((GunData) (Object) this).item;
        if (item instanceof C4Remote || item instanceof SiloDesignatorItem) callback.setReturnValue(false);
    }

    @Inject(method = "countBackupAmmo(Lnet/minecraft/world/entity/Entity;)I", at = @At("HEAD"), cancellable = true)
    private void helldivers$countBackpackCharges(Entity shooter, CallbackInfoReturnable<Integer> callback) {
        GunData data = (GunData) (Object) this;
        if (data.item instanceof C4Remote) callback.setReturnValue(data.backupAmmoCount.get());
        if (data.item instanceof SiloDesignatorItem) callback.setReturnValue(0);
    }
}
