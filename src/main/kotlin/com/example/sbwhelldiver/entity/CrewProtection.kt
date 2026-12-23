package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.MOD_ID
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.bus.api.EventPriority
import com.atsuishio.superbwarfare.init.ModDamageTypes
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import java.util.WeakHashMap

@EventBusSubscriber(modid = MOD_ID)
object CrewProtection {
    private data class Exit(val tick: Long, val vehicleId: Int)
    private val exits = WeakHashMap<ServerPlayer, Exit>()

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun protect(event: LivingIncomingDamageEvent) {
        val player = event.entity as? ServerPlayer ?: return
        val source = event.source
        val vehicle = player.vehicle
        if ((vehicle is BastionEntity || vehicle is PatriotEntity) && ArmorRules.fromBug(source)) {
            event.isCanceled = true
            vehicle.hurt(source, event.amount)
            return
        }
        if (!isBlast(source) || source is SentryExplosion.CabinBlast) return
        if (vehicle !is BastionEntity && vehicle !is PatriotEntity) {
            // An explosion can destroy the hull before it iterates the crew.
            // SBW also schedules the wreck's own explosion one tick later.
            val exit = exits[player] ?: return
            val age = player.level().gameTime - exit.tick
            if (age != 0L && !(age == 1L && source.directEntity?.id == exit.vehicleId)) return
        }
        event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    fun bugArmor(event: LivingIncomingDamageEvent) {
        val factor = ArmorRules.againstBug(event.entity, event.source) ?: return
        if (factor == 0f) {
            event.isCanceled = true
            return
        }
        event.amount *= factor
        event.addReductionModifier(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ARMOR) { _, _ -> 0f }
    }

    // A pheromone ball normally marks only LivingEntity hits. The hull can intercept it first.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun markCrew(event: net.neoforged.neoforge.event.entity.ProjectileImpactEvent) {
        val ball = event.projectile
        if (ball.level().isClientSide) return
        val hit = event.rayTraceResult as? net.minecraft.world.phys.EntityHitResult ?: return
        val target = hit.entity
        if (target !is BastionEntity && target !is PatriotEntity) return
        val types = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
        if (types.getKey(ball.type).toString() != "termicraft:pheromone_ball") return
        val effect = net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getHolder(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("termicraft", "pheromone_mark")
        ).orElse(null) ?: return
        for (passenger in target.passengers) if (passenger is ServerPlayer) {
            passenger.addEffect(net.minecraft.world.effect.MobEffectInstance(effect, -1), ball.owner)
        }
    }

    // Apply once to the player, never to armor plating, mobs or the projectile's direct hit.
    @SubscribeEvent(priority = EventPriority.HIGH)
    fun reduceBlast(event: LivingIncomingDamageEvent) {
        if (event.entity !is ServerPlayer) return
        val direct = event.source.directEntity
        // Acid spray and a ruptured sac share a damage type. Only the latter is fired on death.
        val specialBlast = direct != null && when (net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(direct.type).toString()) {
            "termicraft:bile_spewer_mortar", "termicraft:dragonroach_fireball" -> true
            "termicraft:bile_spewer", "termicraft:nursing_spewer", "termicraft:acid_charger", "termicraft:bile_spitter" -> !direct.isAlive
            else -> false
        }
        if (isBlast(event.source) || specialBlast) event.amount *= .5f
    }

    internal fun isBlast(source: net.minecraft.world.damagesource.DamageSource) =
        source.`is`(DamageTypeTags.IS_EXPLOSION) || SentryExplosion.bypassesShields(source) ||
            source.`is`(ModDamageTypes.PROJECTILE_EXPLOSION) || source.`is`(ModDamageTypes.CUSTOM_EXPLOSION) ||
            source.`is`(ModDamageTypes.VEHICLE_EXPLOSION)

    fun eject(vehicle: Entity, pilot: ServerPlayer, index: Int) {
        exits[pilot] = Exit(vehicle.level().gameTime, vehicle.id)
        val tank = vehicle is BastionEntity
        val distances = if (tank) doubleArrayOf(5.0, 4.4, 3.9) else doubleArrayOf(3.5, 2.65, 2.2)
        val offsets = if (tank) doubleArrayOf(-.55, .55, -1.65, 1.65) else doubleArrayOf(0.0, -1.2, 1.2)
        val world = vehicle.level()
        val hatch = vehicle.position().add(0.0,2.0,0.0)
        val back = Vec3.directionFromRotation(0f,vehicle.yRot+180f)
        val side = Vec3.directionFromRotation(0f,vehicle.yRot+90f)
        pilot.stopRiding()
        // Prefer the rear hatch, then either rear quarter. Leave the normal
        // dismount untouched if every route is blocked.
        for (distance in distances) {
            for (i in offsets.indices) {
                val offset = offsets[(index + i) % offsets.size]
                for (rise in doubleArrayOf(0.0,.6,-.75)) {
                    val exit = hatch.add(back.scale(distance)).add(side.scale(offset)).add(0.0,rise,0.0)
                    val box = pilot.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(exit)
                    if (!world.worldBorder.isWithinBounds(box) || !world.noCollision(pilot,box)) continue
                    if (world.clip(net.minecraft.world.level.ClipContext(hatch,exit,
                            net.minecraft.world.level.ClipContext.Block.COLLIDER,
                            net.minecraft.world.level.ClipContext.Fluid.NONE,vehicle)).type !=
                        net.minecraft.world.phys.HitResult.Type.MISS) continue
                    pilot.teleportTo(exit.x,exit.y,exit.z)
                    pilot.deltaMovement = back.scale(.42).add(0.0,.23,0.0)
                    pilot.hurtMarked = true
                    pilot.fallDistance = 0f
                    return
                }
            }
        }
    }
}
