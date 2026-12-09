package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.MOD_ID
import net.minecraftforge.eventbus.api.EventPriority
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod.EventBusSubscriber
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent
import net.minecraftforge.event.entity.player.AttackEntityEvent
import net.minecraftforge.event.entity.player.PlayerInteractEvent

@EventBusSubscriber(modid = MOD_ID)
object FrvDriverInteractions {
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun useItem(event: PlayerInteractEvent.RightClickItem) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun useBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun interactWithEntity(event: PlayerInteractEvent.EntityInteract) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun interactWithEntityAt(event: PlayerInteractEvent.EntityInteractSpecific) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun attack(event: AttackEntityEvent) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun breakBlock(event: PlayerInteractEvent.LeftClickBlock) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun startUsing(event: LivingEntityUseItemEvent.Start) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun continueUsing(event: LivingEntityUseItemEvent.Tick) {
        if (FrvEntity.isDriving(event.entity)) event.isCanceled = true
    }
}
