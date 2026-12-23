package com.example.sbwhelldiver.effect

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.FlameClock
import com.example.sbwhelldiver.init.ModEffects
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player

object FlameDamage {
    private const val OWNER = "HelldiverFlameOwner"
    fun source(target: LivingEntity, id: String, attacker: Entity? = null, direct: Entity? = attacker): DamageSource {
        val key = ResourceKey.create(Registries.DAMAGE_TYPE,ResourceLocation.fromNamespaceAndPath(MOD_ID,id))
        return DamageSource(target.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(key),direct,attacker)
    }
    fun ignite(target: LivingEntity, attacker: Entity? = null) {
        if (target.vehicle is VehicleEntity) return
        if (target.fireImmune() || target.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)) return
        attacker?.let { target.persistentData.putUUID(OWNER,it.uuid) }
        target.addEffect(MobEffectInstance(ModEffects.BURNING,60,0,false,true,true))
        // Only the visual fire timer is vanilla. Its damage is intercepted while BURNING is present.
        target.remainingFireTicks = maxOf(target.remainingFireTicks,60)
    }
    fun hit(target: LivingEntity, attacker: Entity, damage: Float = FlameClock.DIRECT_DAMAGE_PER_JET) {
        target.hurt(source(target,"flame_jet",attacker),damage)
        ignite(target,attacker)
        if (target !is Player) target.addEffect(MobEffectInstance(ModEffects.PANIC,20,0,false,true,true))
    }
    fun igniteHeavy(target: LivingEntity, attacker: Entity? = null) {
        if (target.vehicle is VehicleEntity) return
        ignite(target,attacker)
        if (target.fireImmune() || target.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)) return
        target.addEffect(MobEffectInstance(ModEffects.HEAVY_BURNING,20,0,false,true,true))
    }
    fun burn(target: LivingEntity, heavy: Boolean = false) {
        if (target.fireImmune() || target.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)) return
        val server = target.level() as? net.minecraft.server.level.ServerLevel ?: return
        val attacker = if(target.persistentData.hasUUID(OWNER)) server.getEntity(target.persistentData.getUUID(OWNER)) else null
        target.hurt(source(target,if(heavy) "heavy_burning" else "sentry_burning",attacker),if(heavy) 20f else 10f)
    }
}
