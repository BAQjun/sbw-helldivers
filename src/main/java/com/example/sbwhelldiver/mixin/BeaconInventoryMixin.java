package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.item.BeaconQuickSlot;
import com.example.sbwhelldiver.item.C4Loadout;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
abstract class BeaconInventoryMixin {
    @Unique
    private Player sbwHelldiver$owner() {
        return ((Inventory) (Object) this).player;
    }

    @Inject(method = "getSelected", at = @At("HEAD"), cancellable = true)
    private void sbwHelldiver$selectedBeacon(CallbackInfoReturnable<ItemStack> callback) {
        ItemStack remote = C4Loadout.INSTANCE.selected(sbwHelldiver$owner());
        if (remote != null) {
            callback.setReturnValue(remote);
            return;
        }
        ItemStack beacon = BeaconQuickSlot.INSTANCE.selected(sbwHelldiver$owner());
        if (beacon != null) callback.setReturnValue(beacon);
    }

    @Inject(method = "removeFromSelected", at = @At("HEAD"), cancellable = true)
    private void sbwHelldiver$dropSelectedBeacon(boolean entireStack, CallbackInfoReturnable<ItemStack> callback) {
        if (C4Loadout.INSTANCE.selected(sbwHelldiver$owner()) != null) {
            C4Loadout.INSTANCE.deselect(sbwHelldiver$owner());
            callback.setReturnValue(ItemStack.EMPTY);
            return;
        }
        ItemStack removed = BeaconQuickSlot.INSTANCE.removeSelected(sbwHelldiver$owner());
        if (removed != null) callback.setReturnValue(removed);
    }
}
