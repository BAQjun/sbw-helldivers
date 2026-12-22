package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity
import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModSounds
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.*
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import net.minecraft.core.particles.ParticleTypes
import kotlin.math.PI

import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.tags.DamageTypeTags
import com.atsuishio.superbwarfare.init.ModDamageTypes
import com.atsuishio.superbwarfare.tools.OBB

class PatriotRocketEntity(type: EntityType<out com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity>, level: Level) :
    SentryCannonShellEntity(type, level) {
    override val innerBlastRadius get() = 1.0
    init {
        setDamage(200f)
        setExplosionDamage(64f)
        setExplosionRadius(2f)
    }
}

class PatriotEntity(type: EntityType<*>, level: Level) : VehicleEntity(type, level) {
    companion object {
        private fun intField() = SynchedEntityData.defineId(PatriotEntity::class.java, EntityDataSerializers.INT)
        private val ROCKETS = intField()
        private val AMMO = intField()
        private val SPIN = intField()
        private val PITCH = intField()
        // Same order as the four limb boxes in patriot.json.
        private val LIMBS = Array(4) { SynchedEntityData.defineId(PatriotEntity::class.java, EntityDataSerializers.FLOAT) }
        private val KEYS = arrayOf("LauncherHP","GunHP","LeftLegHP","RightLegHP")
    }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        super.defineSynchedData(builder)
        builder.define(ROCKETS,14)
        builder.define(AMMO,1350)
        builder.define(SPIN,0)
        builder.define(PITCH,0)
        for (i in LIMBS.indices) builder.define(LIMBS[i], if (i < 2) 120f else 90f)
    }

    val rockets get() = entityData.get(ROCKETS)
    val rounds get() = entityData.get(AMMO)
    fun limb(i: Int) = entityData.get(LIMBS[i])
    private var struck: Int? = null
    private var trigger: Player? = null
    private var expiry = 0L
    private var launch = false
    private var fire = false
    private var cooldown = 0
    private var lastElevation = 0f
    private var traverseTicks = 0
    private var oldPitch = 0f
    private var spinAngle = 0f
    private var spinStep = 0f
    val gait = PatriotGait()
    fun rotor(t: Float) = spinAngle + t * spinStep
    fun pitchAt(t: Float) = Mth.lerp(t, oldPitch, entityData.get(PITCH) / 100f)

    override fun hidePassenger(index: Int) = true
    override fun supportEntities() = Unit

    override fun getCameraRotation(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): net.minecraft.world.phys.Vec2? =
        if (isFirstPerson && !isWreck) net.minecraft.world.phys.Vec2(player.getViewYRot(partialTicks), player.getViewXRot(partialTicks))
        else super.getCameraRotation(partialTicks, player, zoom, isFirstPerson)

    private fun cockpit(t: Float) = point(t, 0.0, 3.27 + gait.sample(0,t), .28)
    fun bore(t: Float) = Vec3.directionFromRotation(pitchAt(t), getYaw(t))
    fun aimPoint(t: Float) = cockpit(t).add(bore(t).scale(80.0))

    override fun getCameraPosition(partialTicks: Float, player: Player, zoom: Boolean, isFirstPerson: Boolean): Vec3? =
        if (isFirstPerson) cockpit(partialTicks)
        else super.getCameraPosition(partialTicks,player,zoom,false)

    override fun travel() {
        val driver = getNthEntity(0) as? Player
        if (driver == null || isWreck) {
            deltaMovement = deltaMovement.multiply(.6,1.0,.6)
            return
        }
        yRot += Mth.wrapDegrees(driver.yRot - yRot).coerceIn(-5f,5f)
        if (!level().isClientSide) entityData.set(PITCH,(driver.xRot.coerceIn(-45f,45f)*100).toInt())
        val x = leftInputDown.compareTo(rightInputDown).toDouble()
        val z = forwardInputDown.compareTo(backInputDown).toDouble()
        val speed = if (z == 0.0) 2.0/.98333 else if (x == 0.0) 4.95/1.61667 else 3.96/1.3
        val velocity = Vec3(x,0.0,z).normalize().scale(speed/20).yRot(-yRot*Mth.DEG_TO_RAD)
        deltaMovement = Vec3(velocity.x,deltaMovement.y,velocity.z)
    }

    override fun updateOBB() {
        super.updateOBB()
        for (i in 0..1) if (limb(i) <= 0f)
            obb.getOrNull(i)?.getOBB()?.setExtents(Vector3d())
    }

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        val prev = struck
        struck = if (level().isClientSide || isWreck) null else aimedLimb(source)
        val i = struck
        val before = i?.let(::limb)
        return try {
            super.hurt(source,amount) || (i != null && before != null && limb(i) < before)
        } finally {
            struck = prev
        }
    }

    override fun onHurt(amount: Float, attacker: Entity?, send: Boolean) {
        val i = struck
        if (i == null || !send || amount <= 0 || !amount.isFinite()) {
            super.onHurt(amount,attacker,send)
            return
        }
        val remaining = (limb(i)-amount).coerceAtLeast(0f)
        entityData.set(LIMBS[i],remaining)
        if (i >= 2) {
            super.onHurt(amount,attacker,true)
            if (remaining == 0f && health > 0f && !isWreck) {
                health = 0f
                destroy()
            }
        }
    }

    fun controls(player: Player, primary: Boolean, secondary: Boolean) {
        if (player !== getNthEntity(0) || !player.isAlive || player.isSpectator || isWreck) return
        trigger = player
        expiry = level().gameTime + 4
        launch = primary
        fire = secondary
    }

    override fun baseTick() {
        oldPitch = entityData.get(PITCH)/100f
        super.baseTick()
        if (level().isClientSide) {
            gait.tick(this)
            spinAngle = (spinAngle + spinStep) % 360f
            spinStep = entityData.get(SPIN)*6f
            return
        }
        val server = level() as? ServerLevel ?: return
        val player = trigger?.takeIf { it === getNthEntity(0) && it.isAlive && !it.isSpectator && server.gameTime <= expiry && !isWreck }
        if (player == null) trigger = null
        cooldown = if (cooldown > 0) cooldown-3 else 0
        val pitch = entityData.get(PITCH)/100f
        if (player != null && kotlin.math.abs(pitch-lastElevation) >= .35f && (limb(0)>0 || limb(1)>0)) {
            if (traverseTicks == 0) sound(server,position(),"patriot_servo_start",.25f)
            traverseTicks = 2
        } else if (traverseTicks > 0 && --traverseTicks == 0) {
            sound(server,position(),"patriot_servo_stop",.22f)
        }
        lastElevation = pitch
        val before = entityData.get(SPIN)
        val spinning = fire && player != null && rounds > 0 && limb(1)>0
        val spin = (before + if (spinning) 1 else -1).coerceIn(0,20)
        entityData.set(SPIN,spin)
        if (spinning && spin < 20) {
            if (before == 0) sound(server,position(),"patriot_up",.35f)
            sound(server,position(),"patriot_spin",.14f)
        }
        if (spin == 19 && before == 20) sound(server,position(),"patriot_down",.4f)
        if (player == null) return
        val dir = Vec3.directionFromRotation(entityData.get(PITCH)/100f,yRot)
        val target = cockpit(1f).add(dir.scale(80.0))
        if (launch && rockets > 0 && limb(0)>0 && cooldown<=0) {
            val shell = ModEntities.PATRIOT_ROCKET.get().create(server) ?: return
            val tip = muzzle(1.38,3.28,1.13)
            val d = target.subtract(tip).normalize()
            shell.owner = player
            shell.setPos(tip)
            shell.setCustomGravity(.01f)
            shell.shoot(d.x,d.y,d.z,5f,0f)
            if (server.addFreshEntity(shell)) {
                entityData.set(ROCKETS,rockets-1)
                cooldown += 40
                for (i in 1..4) sound(server,tip,"patriot_rocket$i",.45f)
                server.sendParticles(ParticleTypes.FLAME,tip.x,tip.y,tip.z,9,.09,.09,.09,.07)
            }
        }
        if (spin == 20 && spinning) {
            val bullet = ModEntities.SENTRY_BULLET.get().create(server) as? SentryBulletEntity ?: return
            val tip = muzzle(-1.38,2.75,1.9)
            val d = target.subtract(tip).normalize()
            bullet.owner = player
            bullet.emitterId = id
            bullet.setPos(tip)
            bullet.setDamage(15f)
            bullet.setCustomGravity(.01f)
            bullet.shoot(d.x,d.y,d.z,14f,0f)
            if (server.addFreshEntity(bullet)) {
                entityData.set(AMMO,rounds-1)
                // Keep multi-second reports separate from the 20 Hz mechanical layers.
                if (before < 20) {
                    sound(server,tip,"patriot_report",.38f)
                    sound(server,tip,"patriot_tail",.30f)
                }
                for (i in 1..4) sound(server,tip,"patriot_gun$i",.22f)
                server.sendParticles(ParticleTypes.FLAME,tip.x,tip.y,tip.z,2,.04,.04,.04,.04)
            }
        }
    }

    private fun muzzle(x: Double, y: Double, reach: Double): Vec3 {
        val v = Vec3(x,y-3.28,reach).xRot(-entityData.get(PITCH)/100f*Mth.DEG_TO_RAD)
        return point(1f,v.x,v.y+3.28,v.z-.43)
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        super.addAdditionalSaveData(tag)
        tag.putInt("PatriotRounds",rounds)
        tag.putInt("PatriotRockets",rockets)
        for (i in KEYS.indices) tag.putFloat(KEYS[i],limb(i))
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        super.readAdditionalSaveData(tag)
        if (tag.contains("PatriotRounds")) entityData.set(AMMO,tag.getInt("PatriotRounds").coerceIn(0,1350))
        if (tag.contains("PatriotRockets")) entityData.set(ROCKETS,tag.getInt("PatriotRockets").coerceIn(0,14))
        for (i in KEYS.indices) if (tag.contains(KEYS[i])) entityData.set(LIMBS[i],tag.getFloat(KEYS[i]).coerceIn(0f,if(i<2)120f else 90f))
    }
    override fun hasEnergyStorage() = false
    override val maxEnergy: Int get() = 0
    override var energy: Int
        get() = Int.MAX_VALUE
        set(_) {}
    override fun consumeEnergy(amount: Int) {}

    private fun sound(server: ServerLevel, tip: Vec3, key: String, volume: Float = 1f) {
        ModSounds.EVENTS[key]?.let { server.playSound(null,tip.x,tip.y,tip.z,it.get(),SoundSource.NEUTRAL,volume,1f) }
    }

    private fun point(t: Float, x: Double, y: Double, z: Double): Vec3 {
        val v = getVehicleTransform(t).transformPosition(Vector3d(x,y,z))
        return Vec3(v.x,v.y,v.z)
    }

    private fun aimedLimb(source: DamageSource): Int? {
        if (source.`is`(DamageTypeTags.IS_EXPLOSION) || source.`is`(ModDamageTypes.CUSTOM_EXPLOSION)) return null
        val direct = source.directEntity
        val start: Vec3
        val end: Vec3
        when (direct) {
            is Projectile -> {
                start = direct.position()
                val motion = direct.deltaMovement
                end = start.add(motion).add(motion.normalize().scale(.06))
            }
            is Player -> {
                start = direct.eyePosition
                end = start.add(direct.getViewVector(1f).scale(direct.entityInteractionRange()))
            }
            else -> return null
        }
        val from = Vector3d(start.x, start.y, start.z)
        val to = Vector3d(end.x, end.y, end.z)
        var distance = Double.POSITIVE_INFINITY
        var part: Int? = null
        for ((index,info) in obb.withIndex()) {
            if (index < 4 && limb(index) <= 0) continue
            if (info.part == OBB.Part.COLLISION) continue
            val box = info.getOBB()
            val hit = if (box.contains(start)) from else box.clip(from, to).orElse(null) ?: continue
            val depth = hit.distanceSquared(from)
            if (depth >= distance) continue
            distance = depth
            part = index.takeIf { it < 4 }
        }
        return part
    }
}
