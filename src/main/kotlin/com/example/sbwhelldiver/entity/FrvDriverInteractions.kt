package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.MOD_ID
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent

@EventBusSubscriber(modid = MOD_ID)
object FrvDriverInteractions {
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun useItem(event: PlayerInteractEvent.RightClickItem) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun useBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun interactWithEntity(event: PlayerInteractEvent.EntityInteract) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun interactWithEntityAt(event: PlayerInteractEvent.EntityInteractSpecific) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun attack(event: AttackEntityEvent) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun breakBlock(event: PlayerInteractEvent.LeftClickBlock) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun startUsing(event: LivingEntityUseItemEvent.Start) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun continueUsing(event: LivingEntityUseItemEvent.Tick) {
        if (FrvEntity.blocksHeldItems(event.entity)) event.isCanceled = true
    }
}
