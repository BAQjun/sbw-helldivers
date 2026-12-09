package com.example.sbwhelldiver.compat;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Resolved only when TaCZ is installed. Uses its synchronized gun state. */
public final class TaczShieldAim {
    private TaczShieldAim() {}

    public static boolean isGun(ItemStack stack) {
        return IGun.getIGunOrNull(stack) != null;
    }

    public static boolean aiming(Player player) {
        return IGunOperator.fromLivingEntity(player).getSynIsAiming();
    }

    public static boolean reloading(Player player) {
        return IGunOperator.fromLivingEntity(player).getSynReloadState().getStateType().isReloading();
    }

    public static boolean isSupportedGun(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return false;
        return TimelessAPI.getCommonGunIndex(gun.getGunId(stack))
                .map(index -> "pistol".equals(index.getType()) || "smg".equals(index.getType()))
                .orElse(false);
    }
}
