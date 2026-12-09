package com.example.sbwhelldiver.entity

import com.atsuishio.superbwarfare.init.ModDamageTypes
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.DamageTypeTags
import net.minecraft.util.Mth
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f
import java.util.UUID

import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraftforge.network.NetworkHooks

class C4ChargeEntity(type: EntityType<*>, level: Level) : Entity(type, level) {
    var ownerId: UUID? = null
    private var support: BlockPos? = null
    private var carrierUuid: UUID? = null
    private var lastCarrier: LivingEntity? = null
    private var lerpPosition: Vec3? = null
    private var lerpTicks = 0

    private val face: Direction? get() = entityData.get(FACE).takeIf { it in 0..5 }?.let(Direction::from3DDataValue)

    override fun shouldRenderAtSqrDistance(distance: Double): Boolean = distance < 128.0 * 128.0

    override fun isPickable(): Boolean = !isRemoved

    override fun canBeHitByProjectile(): Boolean = isPickable()

    override fun makeBoundingBox(): AABB = super.makeBoundingBox().move(0.0, -bbHeight * .5, 0.0)

    override fun hurt(source: DamageSource, amount: Float): Boolean {
        val world = level() as? ServerLevel ?: return false
        if (isRemoved || isInvulnerableTo(source) || !amount.isFinite() || amount <= 0f ||
            source.`is`(DamageTypeTags.IS_EXPLOSION)) return false
        if (source.directEntity !is Projectile && !source.`is`(DamageTypeTags.IS_PROJECTILE) &&
            !source.`is`(ModDamageTypes.LASER) && !source.`is`(ModDamageTypes.LASER_HEADSHOT)) return false
        return explode(world, source.entity as? ServerPlayer)
    }

    override fun tick() {
        super.tick()
        val world = level() as? ServerLevel
        if (world == null) {
            val destination = lerpPosition
            if (destination != null && lerpTicks > 0) {
                setPos(position().lerp(destination, 1.0 / lerpTicks))
                lerpTicks--
            }
            return
        }

        if (followCarrier(world)) return
        val attached = support
        if (attached != null) {
            if (!world.hasChunkAt(attached) || !world.getBlockState(attached).getCollisionShape(world, attached).isEmpty) return
            support = null
            entityData.set(FACE, -1)
        }
        val from = position()
        val motion = deltaMovement.add(0.0, -.04, 0.0)
        val to = from.add(motion)
        // Do not make a projectile ray load an otherwise absent chunk.
        if (!world.hasChunkAt(BlockPos.containing(to))) {
            deltaMovement = Vec3.ZERO
            return
        }
        val blockHit = world.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
        val solidHit = blockHit.takeIf { it.type == HitResult.Type.BLOCK }
        val entityHit = findCarrierHit(world, from, solidHit?.location ?: to, motion, solidHit != null)
        val surface = entityHit?.second ?: solidHit
        if (surface != null) {
            val contact = surface.location.add(normal(surface.direction).scale(.016))
            val carrier = entityHit?.first
            if (carrier != null) {
                carrierUuid = carrier.uuid
                lastCarrier = carrier
                val offset = contact.subtract(carrier.position())
                entityData.set(CARRIER_OFFSET, Vector3f(offset.x.toFloat(),
                    (offset.y / carrier.bbHeight).toFloat(), offset.z.toFloat()))
                entityData.set(CARRIER_YAW, carrier.yBodyRot)
                entityData.set(CARRIER_ID, carrier.id)
            } else {
                support = surface.blockPos
            }
            entityData.set(FACE, surface.direction.get3DDataValue())
            deltaMovement = Vec3.ZERO
            setPos(contact)
            C4Audio.play(world, position(), C4Audio.Cue.ATTACH)
        } else {
            setPos(to)
            deltaMovement = motion.scale(.98)
        }
        if (y < world.minBuildHeight - 32) discard()
    }

    override fun lerpTo(x: Double, y: Double, z: Double, yaw: Float, pitch: Float, steps: Int, teleport: Boolean) {
        val destination = Vec3(x, y, z)
        lerpPosition = destination
        // Tracking sends a position every two ticks. Interpolate across the packet interval.
        if (position().distanceToSqr(destination) > 64.0) {
            setPos(destination)
            setOldPosAndRot()
            lerpTicks = 0
        } else {
            lerpTicks = 2
        }
    }

    private fun findCarrierHit(world: ServerLevel, from: Vec3, to: Vec3, motion: Vec3,
                               stoppedByBlock: Boolean): Pair<LivingEntity, BlockHitResult>? {
        val candidates = world.getEntitiesOfClass(LivingEntity::class.java, AABB(from, to).inflate(1e-7)) {
            it.uuid != ownerId && it.isAlive && it.isPickable && !it.isSpectator
        }
        var closest = if (stoppedByBlock) from.distanceToSqr(to) else Double.POSITIVE_INFINITY
        var hit: Pair<LivingEntity, BlockHitResult>? = null
        for (candidate in candidates) {
            val box = candidate.boundingBox
            // A point-blank throw may start inside the target. Recover its entry face on the same ray.
            val inside = box.contains(from)
            val outside = if (inside) from.subtract(motion.normalize().scale(box.xsize + box.ysize + box.zsize + 1.0)) else from
            val surface = AABB.clip(listOf(box), outside, if (inside) from else to, BlockPos.ZERO) ?: continue
            val distance = if (inside) 0.0 else from.distanceToSqr(surface.location)
            if (distance < closest) {
                closest = distance
                hit = candidate to surface
            }
        }
        return hit
    }

    private fun followCarrier(world: ServerLevel): Boolean {
        val uuid = carrierUuid ?: return false
        val carrier = world.getEntity(uuid) as? LivingEntity
        if (carrier != null && carrier.isAlive) {
            lastCarrier = carrier
            entityData.set(CARRIER_ID, carrier.id)
            val destination = carrierPosition(carrier, carrier.position(), carrier.yBodyRot)
            if (world.hasChunkAt(BlockPos.containing(destination))) setPos(destination)
            return true
        }

        val removal = lastCarrier?.removalReason
        lastCarrier = null
        entityData.set(CARRIER_ID, -1)
        // When the carrier unloads with its chunk, retain the UUID for the next load.
        if (carrier == null && removal?.shouldDestroy() != true && removal != RemovalReason.CHANGED_DIMENSION) return true
        carrierUuid = null
        entityData.set(FACE, -1)
        return false
    }

    private fun carrierTurn(yaw: Float) = (entityData.get(CARRIER_YAW) - yaw) * Mth.DEG_TO_RAD

    private fun carrierPosition(carrier: LivingEntity, origin: Vec3, yaw: Float): Vec3 {
        val offset = entityData.get(CARRIER_OFFSET)
        return origin.add(Vec3(offset.x.toDouble(), (offset.y * carrier.bbHeight).toDouble(), offset.z.toDouble())
            .yRot(carrierTurn(yaw)))
    }

    private fun clientCarrier(): LivingEntity? =
        entityData.get(CARRIER_ID).takeIf { it >= 0 }?.let { level().getEntity(it) as? LivingEntity }

    internal fun renderNormal(partial: Float): Vec3? {
        val normal = face?.let(::normal) ?: return null
        val carrier = clientCarrier() ?: return normal
        return normal.yRot(carrierTurn(Mth.rotLerp(partial, carrier.yBodyRotO, carrier.yBodyRot)))
    }

    internal fun renderOffset(partial: Float): Vec3 {
        val carrier = clientCarrier() ?: return Vec3.ZERO
        val yaw = Mth.rotLerp(partial, carrier.yBodyRotO, carrier.yBodyRot)
        return carrierPosition(carrier, carrier.renderPosition(partial), yaw).subtract(renderPosition(partial))
    }

    private fun Entity.renderPosition(partial: Float): Vec3 =
        Vec3(xOld, yOld, zOld).lerp(position(), partial.toDouble())

    private fun normal(direction: Direction): Vec3 = Vec3.atLowerCornerOf(direction.normal)

    fun detonate(owner: ServerPlayer) {
        val world = level() as? ServerLevel ?: return
        if (ownerId == owner.uuid) explode(world, owner)
    }

    private fun explode(world: ServerLevel, instigator: ServerPlayer?): Boolean {
        if (isRemoved || world.getEntity(uuid) !== this) return false
        followCarrier(world)
        if (!world.hasChunkAt(blockPosition())) return false
        discard()
        SentryExplosion.c4(world, this, instigator?.takeIf { it.level() === world }, position())
        return true
    }

    override fun defineSynchedData() {
        entityData.define(FACE, -1)
        entityData.define(CARRIER_ID, -1)
        entityData.define(CARRIER_OFFSET, Vector3f())
        entityData.define(CARRIER_YAW, 0f)
    }

    override fun getAddEntityPacket(): Packet<ClientGamePacketListener> = NetworkHooks.getEntitySpawningPacket(this)

    override fun readAdditionalSaveData(tag: CompoundTag) {
        ownerId = if (tag.hasUUID("Owner")) tag.getUUID("Owner") else null
        if (tag.hasUUID("Carrier")) {
            carrierUuid = tag.getUUID("Carrier")
            entityData.set(CARRIER_OFFSET, Vector3f(tag.getFloat("CarrierX"), tag.getFloat("CarrierHeight"), tag.getFloat("CarrierZ")))
            entityData.set(CARRIER_YAW, tag.getFloat("CarrierYaw"))
        } else if (tag.contains("Support")) {
            support = BlockPos.of(tag.getLong("Support"))
        }
        if (carrierUuid != null || support != null) {
            entityData.set(FACE, tag.getInt("Face").coerceIn(0, 5))
            deltaMovement = Vec3.ZERO
        }
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        ownerId?.let { tag.putUUID("Owner", it) }
        support?.let { tag.putLong("Support", it.asLong()) }
        face?.let { tag.putInt("Face", it.get3DDataValue()) }
        carrierUuid?.let {
            tag.putUUID("Carrier", it)
            val offset = entityData.get(CARRIER_OFFSET)
            tag.putFloat("CarrierX", offset.x)
            tag.putFloat("CarrierHeight", offset.y)
            tag.putFloat("CarrierZ", offset.z)
            tag.putFloat("CarrierYaw", entityData.get(CARRIER_YAW))
        }
    }

    companion object {
        const val WORLD_SCALE = 1.30f
        const val HITBOX_SIZE = .19f * WORLD_SCALE

        private val FACE = SynchedEntityData.defineId(C4ChargeEntity::class.java, EntityDataSerializers.INT)
        private val CARRIER_ID = SynchedEntityData.defineId(C4ChargeEntity::class.java, EntityDataSerializers.INT)
        private val CARRIER_OFFSET = SynchedEntityData.defineId(C4ChargeEntity::class.java, EntityDataSerializers.VECTOR3)
        private val CARRIER_YAW = SynchedEntityData.defineId(C4ChargeEntity::class.java, EntityDataSerializers.FLOAT)
    }
}
