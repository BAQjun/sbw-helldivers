package com.example.sbwhelldiver.item

import com.atsuishio.superbwarfare.data.gun.toGunData
import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.data.gun.ShootParameters
import com.atsuishio.superbwarfare.item.gun.GunItem
import com.example.sbwhelldiver.client.SiloDesignatorVisual
import com.example.sbwhelldiver.entity.ItemDeliveryHellpodEntity
import com.example.sbwhelldiver.entity.SiloMissileEntity
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.Level
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions
import java.util.UUID
import java.util.function.Consumer

class SiloDesignatorItem(properties: Properties) : GunItem(properties) {
    override fun hasMeleeAttack(data: GunData) = false
    override fun canEditAttachments(data: GunData) = false
    override fun canShoot(data: GunData, shooter: Entity?) = shooter is Player && missileId(data.stack) == null

    override fun shoot(parameters: ShootParameters) {
        val player = parameters.shooter as? ServerPlayer ?: return
        val stack = parameters.data.stack
        if (!player.isAlive || player.isSpectator || player.mainHandItem !== stack ||
            player.containerMenu !== player.inventoryMenu || missileId(stack) != null) return
        val silo = siloId(stack)?.let(player.serverLevel()::getEntity) as? ItemDeliveryHellpodEntity
        if (silo?.triggerSilo(player, true) != true) {
            player.displayClientMessage(Component.translatable("message.sbw_helldiver.silo_unavailable"), true)
        }
    }

    override fun onFireKeyRelease(data: GunData, player: Player, power: Double, zoom: Boolean) {
        if (player is ServerPlayer) stopGuiding(player)
    }

    override fun initializeClient(consumer: Consumer<IClientItemExtensions>) {
        consumer.accept(object : IClientItemExtensions {
            override fun getCustomRenderer() = SiloDesignatorVisual.itemRenderer
        })
    }

    override fun inventoryTick(stack: ItemStack, level: Level, entity: Entity, slot: Int, selected: Boolean) {
        super.inventoryTick(stack, level, entity, slot, selected)
        val player = entity as? ServerPlayer ?: return
        val shot = missileId(stack)
        if (shot == null) {
            val linkedSilo = siloId(stack) ?: return
            // Old stacks can lose the missile UUID when the gun data is saved.
            val silo = player.serverLevel().getEntity(linkedSilo) as? ItemDeliveryHellpodEntity
            if (silo?.siloFired == true) stack.shrink(1) else setCharge(stack, 1)
            return
        }
        val missile = player.serverLevel().getEntity(shot) as? SiloMissileEntity
        if (!selected || missile?.guidedBy(player) != true) {
            missile?.release(player)
            stack.shrink(1)
        }
    }

    override fun onEntityItemUpdate(stack: ItemStack, entity: ItemEntity): Boolean {
        if (entity.level().isClientSide || missileId(stack) == null) return false
        entity.discard()
        return true
    }

    companion object {
        private const val SILO = "SoloSilo"
        private const val SHOT = "SoloSiloMissile"

        private fun read(stack: ItemStack, key: String): UUID? {
            val data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
            return if (data.hasUUID(key)) data.getUUID(key) else null
        }

        private fun bind(stack: ItemStack, key: String, id: UUID) {
            // SBW saves a cached copy of this tag when updating ammunition and handling input.
            requireNotNull(stack.toGunData()).tag.putUUID(key, id)
            CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.putUUID(key, id) }
        }

        private fun setCharge(stack: ItemStack, charge: Int) {
            val data = requireNotNull(stack.toGunData())
            if (data.ammo.get() == charge) return
            data.ammo.set(charge)
            data.save()
        }

        fun link(stack: ItemStack, silo: UUID) {
            bind(stack, SILO, silo)
            setCharge(stack, 1)
        }

        fun siloId(stack: ItemStack) = if (stack.item is SiloDesignatorItem) read(stack, SILO) else null

        fun markFired(stack: ItemStack, missile: UUID) {
            bind(stack, SHOT, missile)
            setCharge(stack, 0)
        }

        fun missileId(stack: ItemStack) = if (stack.item is SiloDesignatorItem) read(stack, SHOT) else null

        fun stopGuiding(player: ServerPlayer) {
            if (!player.isAlive || player.isSpectator) return
            val stack = player.mainHandItem
            if (stack.item !is SiloDesignatorItem) return
            val level = player.serverLevel()
            val silo = siloId(stack)?.let(level::getEntity) as? ItemDeliveryHellpodEntity
            silo?.triggerSilo(player, false)
            val shot = missileId(stack) ?: return
            (level.getEntity(shot) as? SiloMissileEntity)?.release(
                player, sampleFinalPoint = player.containerMenu === player.inventoryMenu
            )
            stack.shrink(1)
        }
    }
}
