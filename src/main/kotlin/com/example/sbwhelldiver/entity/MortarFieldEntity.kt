package com.example.sbwhelldiver.entity

import com.example.sbwhelldiver.init.ModEffects
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModParticles
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraftforge.network.NetworkHooks
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A server-owned circular area; particles are generated locally without per-particle networking. */
class MortarFieldEntity(type: EntityType<out MortarFieldEntity>,level: Level) : Entity(type,level) {
    enum class Kind(val radius: Double,val lifetime: Int,val effectTicks: Int) { GAS(7.0,300,100), EMS(10.0,140,60), SMOKE(15.0,600,0) }
    internal var gasAmplifier = 0
    val orbitalEms get()=entityData.get(ORBITAL_EMS)
    val mineCloud get()=entityData.get(MINE_CLOUD)
    val kind get() = Kind.entries[entityData.get(KIND).coerceIn(0,Kind.entries.lastIndex)]
    val radius get() = entityData.get(AREA_RADIUS).toDouble().takeIf { it>0 } ?: kind.radius
    val effectTicks get() = entityData.get(EFFECT_TICKS).takeIf { it>=0 } ?: kind.effectTicks
    // Small gas footprints need a low canopy rather than the Eagle's tall cloud.
    // A smooth radius curve preserves the 10-block Eagle/smoke height at 12m+.
    val fieldHeight get() = when(kind) {
        Kind.EMS -> 5.0
        Kind.GAS -> (radius * radius / 14.0).coerceIn(4.0,10.0)
        Kind.SMOKE -> 10.0
    }
    val lifetimeTicks get()=entityData.get(LIFETIME).takeIf{it>0}?:kind.lifetime
    val remainingTicks get() = entityData.get(REMAINING)
    init { noPhysics = true }
    override fun defineSynchedData() { entityData.define(ORBITAL_EMS,false); entityData.define(LIFETIME,0);entityData.define(EFFECT_TICKS,-1);entityData.define(MINE_CLOUD,false);entityData.define(AREA_RADIUS,0f);entityData.define(KIND,0);entityData.define(REMAINING,300) }
    override fun readAdditionalSaveData(tag: CompoundTag) {
        entityData.set(EFFECT_TICKS,if(tag.contains("EffectTicks")) tag.getInt("EffectTicks").coerceIn(0,1200) else -1)
        gasAmplifier = tag.getInt("GasAmplifier").coerceIn(0, 1)
        entityData.set(MINE_CLOUD,tag.getBoolean("MineCloud"))
        entityData.set(ORBITAL_EMS,tag.getBoolean("OrbitalEms"))
        entityData.set(KIND,tag.getInt("Kind").coerceIn(0,Kind.entries.lastIndex));entityData.set(AREA_RADIUS,if(tag.contains("Radius"))tag.getDouble("Radius").coerceIn(.1,16.0).toFloat() else 0f)
        entityData.set(LIFETIME,if(tag.contains("Lifetime"))tag.getInt("Lifetime").coerceIn(1,72000)else kind.lifetime)
        entityData.set(REMAINING,tag.getInt("Remaining").coerceIn(0,lifetimeTicks))
    }
    override fun addAdditionalSaveData(tag: CompoundTag) {
        tag.putInt("GasAmplifier", gasAmplifier)
        tag.putBoolean("OrbitalEms",orbitalEms)
        tag.putInt("Lifetime",lifetimeTicks)
        tag.putInt("EffectTicks",effectTicks);tag.putBoolean("MineCloud",mineCloud);tag.putDouble("Radius",radius);tag.putInt("Kind",kind.ordinal);tag.putInt("Remaining",remainingTicks)
    }
    override fun getAddEntityPacket(): Packet<ClientGamePacketListener> = NetworkHooks.getEntitySpawningPacket(this)
    override fun tick() {
        super.tick()
        if (!level().isClientSide) {
            if (remainingTicks <= 0) { discard();return }
            if(kind==Kind.SMOKE) {
                com.example.sbwhelldiver.effect.SmokeOcclusion.register(this)
                entityData.set(REMAINING,remainingTicks-1);return
            }
            val box=AABB(x-radius,y-.25,z-radius,x+radius,y+fieldHeight,z+radius)
            if (kind == Kind.GAS) {
                level().getEntitiesOfClass(PatriotEntity::class.java,box) {
                    (it.x-x)*(it.x-x)+(it.z-z)*(it.z-z) <= radius*radius
                }.forEach { it.exposeToGas(gasAmplifier) }
            }
            level().getEntitiesOfClass(LivingEntity::class.java,box) {
                it.isAlive && !it.isSpectator && (it.x-x)*(it.x-x)+(it.z-z)*(it.z-z) <= radius*radius
            }.forEach { target ->
                if (kind == Kind.GAS) {
                    if (target.vehicle is PatriotEntity) return@forEach
                    target.addEffect(MobEffectInstance(ModEffects.GAS.get(),effectTicks,gasAmplifier,false,true,true))
                    if (target !is Player) target.addEffect(MobEffectInstance(ModEffects.CONFUSION.get(),effectTicks,0,false,true,true))
                } else target.addEffect(MobEffectInstance(ModEffects.STUN.get(),effectTicks,0,false,true,true))
            }
            entityData.set(REMAINING,remainingTicks-1)
        }
    }
    override fun shouldRenderAtSqrDistance(distance: Double)=distance<128.0*128.0
    companion object {
        private val ORBITAL_EMS=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.BOOLEAN)
        private val LIFETIME=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.INT)
        private val EFFECT_TICKS=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.INT)
        private val MINE_CLOUD=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.BOOLEAN)
        private val AREA_RADIUS=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.FLOAT)
        private val KIND=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.INT)
        private val REMAINING=SynchedEntityData.defineId(MortarFieldEntity::class.java,EntityDataSerializers.INT)
        fun create(level: ServerLevel,at: Vec3,kind: Kind,radius: Double=kind.radius,mineCloud: Boolean=false,effectTicks: Int=kind.effectTicks,lifetimeTicks:Int=kind.lifetime,orbitalEms:Boolean=false): MortarFieldEntity {
            val field=MortarFieldEntity(ModEntities.MORTAR_FIELD.get(),level)
            field.setPos(at.add(0.0,.02,0.0))
            field.entityData.set(EFFECT_TICKS,effectTicks.coerceIn(0,1200))
            field.entityData.set(MINE_CLOUD,mineCloud)
            field.entityData.set(ORBITAL_EMS,orbitalEms && kind==Kind.EMS)
            field.entityData.set(AREA_RADIUS,radius.coerceIn(.1,16.0).toFloat())
            field.entityData.set(KIND,kind.ordinal)
            field.entityData.set(LIFETIME,lifetimeTicks.coerceIn(1,72000))
            field.entityData.set(REMAINING,field.lifetimeTicks)
            level.addFreshEntity(field)
            // One short vanilla puff; visual only, with no extra blast damage or sound.
            if(kind==Kind.EMS)level.sendParticles(ParticleTypes.EXPLOSION,at.x,at.y+.6,at.z,1,0.0,0.0,0.0,0.0)
            if(kind==Kind.SMOKE)com.example.sbwhelldiver.effect.SmokeOcclusion.register(field)
            return field
        }
    }
}
