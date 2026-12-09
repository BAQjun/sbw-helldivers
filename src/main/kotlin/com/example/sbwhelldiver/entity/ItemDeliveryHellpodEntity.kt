package com.example.sbwhelldiver.entity



import com.example.sbwhelldiver.init.ModEntities
import com.example.sbwhelldiver.init.ModItems
import com.example.sbwhelldiver.item.SiloDesignatorItem
import net.minecraft.server.level.ServerPlayer

import com.example.sbwhelldiver.init.ModSounds

import net.minecraft.tags.DamageTypeTags

import net.minecraft.nbt.CompoundTag

import net.minecraft.network.syncher.EntityDataAccessor

import net.minecraft.network.syncher.EntityDataSerializers

import net.minecraft.network.syncher.SynchedEntityData

import net.minecraft.server.level.ServerLevel

import net.minecraft.sounds.SoundSource

import net.minecraft.world.InteractionHand

import net.minecraft.world.InteractionResult

import net.minecraft.world.damagesource.DamageSource

import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Pose

import net.minecraft.world.entity.item.ItemEntity

import net.minecraft.world.entity.player.Player

import net.minecraft.world.item.ItemStack

import net.minecraft.world.level.ClipContext

import net.minecraft.world.level.Level

import net.minecraft.world.phys.AABB

import net.minecraft.world.phys.HitResult

import net.minecraft.world.phys.Vec3

import java.util.UUID



/** The shared delivery lift carries two removable items or one fixed installation. */

open class ItemDeliveryHellpodEntity(type: EntityType<*>, level: Level) : AbstractHellpodEntity(type, level) {

    val carriesSoloSilo get() = entityData.get(SILO_PAYLOAD)
    val siloControllerTaken get() = entityData.get(SILO_TAKEN)
    val siloTakenAt get() = entityData.get(SILO_TAKEN_AT)
    private var queuedSiloOperator: UUID? = null
    val siloFired get() = entityData.get(SILO_FIRED)
    fun siloPhaseAge(partial: Float): Float {
        val started = phaseStartTime
        return (if (started >= 0) (level().gameTime - started).toFloat() else phaseAge.toFloat()) + partial
    }
    private var siloRetractAt = Long.MAX_VALUE
    // The vehicle calls getMaxHealth while constructing its synchronized data.
    private var siloHealthProfile = false
    val carriesHellbomb get() = entityData.get(HELLBOMB_PAYLOAD)

    private var deployedHellbomb: UUID? = null



    enum class Side(

        val sign: Int,

        val shield: String,

        val stackKey: String,

        val stackData: EntityDataAccessor<ItemStack>,

        val closedAt: EntityDataAccessor<Long>,

    ) {

        FRONT(-1, "front_shield", "FrontItem", FRONT_ITEM, FRONT_CLOSED),

        REAR(1, "rear_shield", "RearItem", REAR_ITEM, REAR_CLOSED);



        val mount get() = Vec3(0.0, 1.4, sign * .405)

        val pickArea get() = AABB(-.28, .83, .33 * sign, .28, 1.97, .60 * sign)

    }



    override fun defineSynchedData() {

        super.defineSynchedData()

        entityData.define(HELLBOMB_PAYLOAD, false)
        entityData.define(SILO_PAYLOAD, false)
        entityData.define(SILO_TAKEN, false)
        entityData.define(SILO_TAKEN_AT, -1L)
        entityData.define(SILO_FIRED, false)

        for (side in Side.entries) {

            entityData.define(side.stackData, ItemStack.EMPTY)

            entityData.define(side.closedAt, -1L)

        }

    }



    override val deployAnimation = "animation.hellpod.item_delivery_deploy"

    override val retractAnimation = "animation.hellpod.item_delivery_retract"

    override val deployTicks get() = if (carriesSoloSilo) SILO_OPEN_TICKS else LIFT_END

    override val retractTicks get() = if (carriesSoloSilo) SILO_RETRACT_TICKS else 25



    fun setPayload(front: ItemStack, rear: ItemStack) {

        entityData.set(Side.FRONT.stackData, front.copy())

        entityData.set(Side.REAR.stackData, rear.copy())

    }



    override fun getDimensions(pose: Pose): EntityDimensions {
        if (siloHealthProfile) {
            val height = when (phase) {
                Phase.DEPLOYING -> SILO_CONTROLLER_HEIGHT
                Phase.ACTIVE -> if (siloControllerTaken) SILO_OPEN_HEIGHT else SILO_CONTROLLER_HEIGHT
                Phase.RETRACTING -> SILO_OPEN_HEIGHT
                else -> return super.getDimensions(pose)
            }
            return EntityDimensions.scalable(type.width, height)
        }
        return super.getDimensions(pose)
    }

    override fun onSyncedDataUpdated(key: EntityDataAccessor<*>) {
        super.onSyncedDataUpdated(key)
        if (key == SILO_PAYLOAD) siloHealthProfile = carriesSoloSilo
        if (key == SILO_PAYLOAD || key == SILO_TAKEN) refreshDimensions()
    }

    override fun getMaxHealth() = if (siloHealthProfile) 200f else super.getMaxHealth()

    fun loadSoloSilo() {
        entityData.set(SILO_PAYLOAD, true)
        health = getMaxHealth()
    }

    fun siloPickupDistance(player: Player): Double? {
        if (!carriesSoloSilo || siloControllerTaken || phase != Phase.ACTIVE || player.isSpectator) return null
        val eye = player.eyePosition
        val end = eye.add(player.getViewVector(1f).scale(player.getEntityReach()))
        val hit = SILO_PICK_AREA.clip(toLocal(eye), toLocal(end)).orElse(null) ?: return null
        val world = toWorld(hit)
        val block = level().clip(ClipContext(eye, world, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
        return if (block.type == HitResult.Type.MISS) eye.distanceToSqr(world) else null
    }

    private fun takeSiloDesignator(player: Player, hand: InteractionHand): InteractionResult {
        if (hand != InteractionHand.MAIN_HAND || siloPickupDistance(player) == null) return InteractionResult.PASS
        if (!level().isClientSide) {
            val stack = ItemStack(ModItems.SILO_DESIGNATOR.get())
            SiloDesignatorItem.link(stack, uuid)
            if (!player.addItem(stack)) return InteractionResult.FAIL
            entityData.set(SILO_TAKEN_AT, level().gameTime)
            entityData.set(SILO_TAKEN, true)
            SoloSiloAudio.play(level(), player.position(), "pickup", SoundSource.PLAYERS)
        }
        return InteractionResult.sidedSuccess(level().isClientSide)
    }

    fun triggerSilo(player: ServerPlayer, pressed: Boolean): Boolean {
        if (!pressed) {
            if (queuedSiloOperator == player.uuid) queuedSiloOperator = null
            return true
        }
        if (!carriesSoloSilo || !siloControllerTaken || siloFired || phase != Phase.ACTIVE) return false
        if (level().gameTime - siloTakenAt < SILO_READY_TICKS) {
            queuedSiloOperator = player.uuid
            return true
        }
        return launchSiloMissile(player)
    }

    private fun launchSiloMissile(player: ServerPlayer): Boolean {
        val server = level() as? ServerLevel ?: return false
        val missile = ModEntities.SILO_MISSILE.get().create(server) ?: return false
        val start = toWorld(Vec3(0.0, SILO_MOUNT_Y + SILO_MISSILE_Y + SiloMissileEntity.MODEL_ORIGIN_Y, 0.0))
        missile.configure(player, start)
        if (!server.addFreshEntity(missile)) return false
        SiloDesignatorItem.markFired(player.mainHandItem, missile.uuid)
        SoloSiloAudio.play(server, player.eyePosition.add(0.0, -.25, 0.0), "fire", SoundSource.PLAYERS)
        SoloSiloAudio.play(server, start, "launch")
        entityData.set(SILO_FIRED, true)
        siloRetractAt = server.gameTime + 12
        return true
    }

    private fun playSiloMechanism(action: String) {
        for (layer in listOf("a", "b")) {
            val sound = ModSounds.EVENTS.getValue("sfx_solo_silo_${action}_$layer").get()
            level().playSound(null, x, y, z, sound, SoundSource.BLOCKS, 1f, 1f)
        }
    }

    fun loadHellbomb() {

        entityData.set(HELLBOMB_PAYLOAD, true)

    }



    // The shell and the payload occupy the same space. Only the deployed device

    // should intercept hits and screen interactions.

    override fun isPickable() = !carriesHellbomb && super.isPickable()

    override fun canBeCollidedWith() = !carriesHellbomb && super.canBeCollidedWith()



    override fun onActivated() {

        super.onActivated()

        deployHellbomb()

    }



    override fun tickActive() {

        super.tickActive()

        deployHellbomb()
        if (carriesSoloSilo && siloControllerTaken && level().gameTime - siloTakenAt == SILO_RAISE_SOUND_TICK) {
            SoloSiloAudio.play(level(), position(), "raise")
        }
        val operator = queuedSiloOperator ?: return
        val player = (level() as? ServerLevel)?.getPlayerByUUID(operator) as? ServerPlayer
        if (siloFired || player == null || !player.isAlive || player.isSpectator ||
            player.containerMenu !== player.inventoryMenu || SiloDesignatorItem.siloId(player.mainHandItem) != uuid) {
            queuedSiloOperator = null
        } else if (level().gameTime - siloTakenAt >= SILO_READY_TICKS) {
            queuedSiloOperator = null
            launchSiloMissile(player)
        }

    }



    private fun deployHellbomb() {

        if (!carriesHellbomb || deployedHellbomb != null) return

        val server = level() as? ServerLevel ?: return

        val bomb = ModEntities.HELLBOMB.get().create(server) ?: return

        bomb.moveTo(x, y + HELLBOMB_MOUNT_Y, z, yRot, 0f)

        bomb.setDeliveryOwner(ownerUUID)

        bomb.finishDeployment()

        if (server.addFreshEntity(bomb)) deployedHellbomb = bomb.uuid

    }



    protected fun closeSide(side: Side) {

        entityData.set(side.closedAt, level().gameTime)

        playRackSound("shutter", toWorld(side.mount))

    }

    fun item(side: Side): ItemStack = entityData.get(side.stackData)

    open fun shieldAge(side: Side, sampleTime: Double): Float {

        val start = entityData.get(side.closedAt)

        if (start < 0) return 0f

        return (sampleTime - start).toFloat().coerceIn(0f, SHUTTER_TICKS.toFloat())

    }



    fun toWorld(local: Vec3): Vec3 = position().add(local.yRot(modelRotation()))

    protected fun toLocal(world: Vec3): Vec3 = world.subtract(position()).yRot(-modelRotation())

    private fun modelRotation() = Math.toRadians(180.0 - yRot).toFloat()



    override fun interactAt(player: Player, hit: Vec3, hand: InteractionHand) = interact(player, hand)



    override fun interact(player: Player, hand: InteractionHand): InteractionResult {
        if (carriesSoloSilo) return takeSiloDesignator(player, hand)

        if (phase != Phase.ACTIVE || player.isSpectator) return InteractionResult.PASS

        val eye = player.eyePosition

        val end = eye.add(player.getViewVector(1f).scale(player.getEntityReach()))

        val localEye = toLocal(eye)

        val side = if (localEye.z < 0) Side.FRONT else Side.REAR

        val stack = item(side)

        if (stack.isEmpty) return InteractionResult.PASS

        val hit = side.pickArea.clip(localEye, toLocal(end)).orElse(null) ?: return InteractionResult.PASS

        if (level().clip(ClipContext(eye, toWorld(hit), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))

                .type != HitResult.Type.MISS) return InteractionResult.PASS



        if (!level().isClientSide) {

            val received = stack.copy()

            if (!player.addItem(received)) return InteractionResult.FAIL

            entityData.set(side.stackData, ItemStack.EMPTY)

            entityData.set(side.closedAt, level().gameTime)

            playRackSound("shutter", toWorld(side.mount))

            if (shouldRetract()) enterPhase(Phase.RETRACTING)

        }

        return InteractionResult.sidedSuccess(level().isClientSide)

    }



    override fun tick() {

        super.tick()

        if (level().isClientSide) return

        if (carriesSoloSilo) {
            if (phase == Phase.DEPLOYING && phaseAge == 8) SoloSiloAudio.play(level(), position(), "deploy")
            if (phase == Phase.RETRACTING && phaseAge == SILO_IRIS_START_TICK) playSiloMechanism("retract")
        } else if (phase == Phase.DEPLOYING && phaseAge == LIFT_START) playRackSound("deploy", position())
    }

    override fun onRetracting() {
        if (carriesSoloSilo && phase == Phase.RETRACTING) playSiloMechanism("lid")
        else if (!carriesSoloSilo) playRackSound("retract", position())

    }



    protected fun playRackSound(action: String, pos: Vec3) {

        // Each weapon-rack event plays two independently randomized layers.

        for (layer in listOf("a", "b")) {

            val sound = ModSounds.EVENTS.getValue("sfx_item_delivery_" + action + "_" + layer).get()

            level().playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.BLOCKS, 1f, 1f)

        }

    }



    override fun automaticRetractionEnabled() = true

    override fun shouldRetract(): Boolean {
        if (carriesSoloSilo) return siloFired && level().gameTime >= siloRetractAt

        if (!carriesHellbomb) return Side.entries.all { item(it).isEmpty }

        val server = level() as? ServerLevel ?: return false

        val bomb = deployedHellbomb ?: return false

        return server.getEntity(bomb) == null

    }



    override fun hurt(source: DamageSource, amount: Float): Boolean {

        if (carriesHellbomb || level().isClientSide || isRemoved || !amount.isFinite() || amount <= 0 || isInvulnerableTo(source)) return false

        val damage = if (source.`is`(DamageTypeTags.IS_EXPLOSION)) amount * SentryHellpodEntity.EXPLOSION_MULTIPLIER

            else getDamageModifier().compute(this, source, amount)

        val before = health

        onHurt(damage, source.entity, true)

        if (health <= 0) destroy()

        return health < before || isRemoved

    }



    override fun destroy() {

        if (level().isClientSide || isRemoved) return

        dropPayload()

        discard()

    }



    override fun kill() {

        if (!level().isClientSide && !isRemoved) dropPayload()

        super.kill()

    }



    private fun dropPayload() {

        for (side in Side.entries) {

            val stack = item(side)

            if (stack.isEmpty) continue

            entityData.set(side.stackData, ItemStack.EMPTY)

            val pos = toWorld(side.mount)

            val drop = ItemEntity(level(), pos.x, pos.y, pos.z, stack)

            drop.setDefaultPickUpDelay()

            level().addFreshEntity(drop)

        }

    }



    override fun addAdditionalSaveData(tag: CompoundTag) {

        super.addAdditionalSaveData(tag)
        if (carriesSoloSilo) {
            tag.putBoolean("SoloSilo", true)
            tag.putBoolean("SiloTaken", siloControllerTaken)
            if (siloControllerTaken) tag.putLong("SiloTakenAt", siloTakenAt)
            tag.putBoolean("SiloFired", siloFired)
            tag.putLong("SiloRetractAt", siloRetractAt)
        }

        if (carriesHellbomb) {

            tag.putBoolean("HellbombPayload", true)

            deployedHellbomb?.let { tag.putUUID("DeployedHellbomb", it) }

        }

        for (side in Side.entries) {

            val stack = item(side)

            if (!stack.isEmpty) tag.put(side.stackKey, stack.save(CompoundTag()))

            tag.putLong(side.stackKey + "ClosedAt", entityData.get(side.closedAt))

        }

    }



    override fun readAdditionalSaveData(tag: CompoundTag) {

        entityData.set(SILO_PAYLOAD, tag.getBoolean("SoloSilo"))
        super.readAdditionalSaveData(tag)
        val taken = tag.getBoolean("SiloTaken")
        entityData.set(SILO_TAKEN_AT, when {
            tag.contains("SiloTakenAt") -> tag.getLong("SiloTakenAt")
            taken -> level().gameTime - SILO_RAISE_TICKS
            else -> -1L
        })
        entityData.set(SILO_TAKEN, taken)
        entityData.set(SILO_FIRED, tag.getBoolean("SiloFired"))
        if (tag.contains("SiloRetractAt")) siloRetractAt = tag.getLong("SiloRetractAt")

        entityData.set(HELLBOMB_PAYLOAD, tag.getBoolean("HellbombPayload"))

        deployedHellbomb = if (tag.hasUUID("DeployedHellbomb")) tag.getUUID("DeployedHellbomb") else null

        for (side in Side.entries) {

            val stack = ItemStack.of( tag.getCompound(side.stackKey))

            entityData.set(side.stackData, if (stack.isEmpty) stack else stack.copyWithCount(1))

            val closedKey = side.stackKey + "ClosedAt"

            entityData.set(side.closedAt, if (tag.contains(closedKey)) tag.getLong(closedKey) else -1L)

        }

    }



    companion object {

        // The extracted 60 Hz rack moves up in frames 0-15; the shutters move in frames 14-42.

        const val SHUTTER_TICKS = 14

        const val SHUTTER_START = 14f / 3f

        const val LIFT_START = 9

        const val LIFT_END = 14

        // Preserve the fast end of the original drop, with a short moving lead-in so

        // the last shutter can visibly rise while the rack is already retracting.

        const val LOWER_MAIN_START = 9

        const val LOWER_TICKS = 16

        // The authored base starts .184 blocks above the fixed device's origin.

        // Match the bomb's feet to the native elevator platform at full extension.
        const val HELLBOMB_MOUNT_Y = -3.75 / 16.0 - HellbombEntity.MODEL_FOOT_Y

        const val SILO_CALL_TICKS = 60
        const val SILO_OPEN_TICKS = 40
        const val SILO_RAISE_TICKS = 47
        private const val SILO_RAISE_SOUND_TICK = 18L
        private const val SILO_READY_TICKS = 24
        const val SILO_RETRACT_TICKS = 45
        const val SILO_LID_CLOSE_TICKS = 16
        // The shared item-pod clip holds the iris open until 0.90 s, then closes it by 1.25 s.
        const val SILO_IRIS_START_TICK = 18
        const val SILO_IRIS_CLOSE_TICK = 25
        const val SILO_MOUNT_Y = -3.75 / 16.0
        const val SILO_MISSILE_Y = -11.0 / 16.0
        // Model heights above the drop pod rim with the cradle extended or stowed.
        private const val SILO_CONTROLLER_HEIGHT = 1.36f
        private const val SILO_OPEN_HEIGHT = .93f
        const val SILO_MOUTH_RADIUS = 9.65f / 16f
        private val SILO_PICK_AREA = AABB(-.26, SILO_MOUNT_Y + .95, -.58, .26, SILO_MOUNT_Y + 1.55, -.25)
        private val SILO_PAYLOAD = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val SILO_TAKEN = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val SILO_TAKEN_AT = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.LONG)
        private val SILO_FIRED = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.BOOLEAN)
        private val HELLBOMB_PAYLOAD = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.BOOLEAN)

        private val FRONT_ITEM = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.ITEM_STACK)

        private val REAR_ITEM = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.ITEM_STACK)

        private val FRONT_CLOSED = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.LONG)

        private val REAR_CLOSED = SynchedEntityData.defineId(ItemDeliveryHellpodEntity::class.java, EntityDataSerializers.LONG)

    }

}
