package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.item.HellbombBackpack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class ArmedHellbombSlotMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void helldivers$protectArmedPack(int slot, int button, ClickType click, Player player, CallbackInfo ci) {
        AbstractContainerMenu menu = (AbstractContainerMenu) (Object) this;
        if (slot < 0 || slot >= menu.slots.size()) return;
        var stack = menu.getSlot(slot).getItem();
        if (!HellbombBackpack.Companion.armed(stack)) return;
        if (click == ClickType.THROW && player instanceof ServerPlayer serverPlayer) {
            HellbombBackpack.Companion.throwPack(serverPlayer, stack);
        }
        ci.cancel();
    }
}

