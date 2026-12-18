package com.example.sbwhelldiver.compat;

import com.example.sbwhelldiver.client.TaczShieldBash;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.example.sbwhelldiver.entity.HmgEmplacementEntity;
import com.example.sbwhelldiver.entity.PlayerHellpodEntity;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class TaczGunEvents {
    private TaczGunEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void melee(GunMeleeEvent event) {
        if (FrvEntity.blocksHeldItems(event.getShooter())) {
            event.setCanceled(true);
            return;
        }
        if (event.getLogicalSide().isClient() && event.getShooter() instanceof Player player) {
            TaczShieldBash.startRemote(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void reload(GunReloadEvent event) {
        if (FrvEntity.blocksHeldItems(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void shoot(GunShootEvent event) {
        if ((FrvEntity.blocksHeldItems(event.getShooter()) || event.getShooter().getVehicle() instanceof HmgEmplacementEntity || event.getShooter().getVehicle() instanceof PlayerHellpodEntity)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void fire(GunFireEvent event) {
        if ((FrvEntity.blocksHeldItems(event.getShooter()) || event.getShooter().getVehicle() instanceof HmgEmplacementEntity || event.getShooter().getVehicle() instanceof PlayerHellpodEntity)) event.setCanceled(true);
    }
}
