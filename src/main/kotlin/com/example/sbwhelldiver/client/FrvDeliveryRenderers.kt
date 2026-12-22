package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.MOD_ID
import com.example.sbwhelldiver.entity.FrvEntity
import com.example.sbwhelldiver.entity.PelicanDeliveryEntity
import com.example.sbwhelldiver.init.ModSounds
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.ParticleStatus
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.phys.Vec3
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.event.TickEvent
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.asin
import kotlin.math.sin

class FrvRenderer(context: EntityRendererProvider.Context) : EntityRenderer<FrvEntity>(context) {
    init { shadowRadius = 1.2f }

    override fun getTextureLocation(entity: FrvEntity) = BeaconModel.WHITE

    override fun render(entity: FrvEntity, yaw: Float, partial: Float, pose: PoseStack,
                        buffers: MultiBufferSource, light: Int) {
        pose.pushPose()
        pose.translate(0.0, entity.rotateOffsetHeight, 0.0)
        pose.mulPose(entity.chassisRotation(partial))
        pose.translate(0f, -entity.chassisSag(partial), 0f)
        pose.mulPose(entity.tireChassisRotation(partial))
        val heave = entity.heave(partial)
        pose.translate(0.0, heave - entity.rotateOffsetHeight, 0.0)
        val reloadTime = entity.gunReloadTime(partial)
        val handProfile = if (reloadTime >= 0f || HmgClient.mountedFrv() === entity) ShieldPoseSettings.get().frvGun else null
        val reload = if (reloadTime >= 0f) handProfile?.reload(reloadTime) else null
        val steering = entity.steer(partial) * Mth.DEG_TO_RAD
        val flatWheels = mutableSetOf<String>()
        val suspension = buildMap {
            // Map full steering input to 90 degrees of steering wheel travel per side.
            val columnTilt = Mth.SQRT_OF_TWO * .5f
            put("steering_wheel", MachineMesh.NodeMotion(rotation =
                Quaternionf().rotationAxis(steering * (90f / 24f), 0f, columnTilt, -columnTilt)))
            val gun = entity.gunAngles(partial)
            put(if (entity.isSupply) "roof_traverse" else "horizontal_axis", MachineMesh.NodeMotion(rotation = Quaternionf().rotationY(-gun.x * Mth.DEG_TO_RAD)))
            // The clip supplies the vertical reload pitch. Fade the live gun pitch out as it rises.
            val livePitch = gun.y * (1f - (reload?.lift ?: 0f))
            if (entity.isSupply) {
                val fold = entity.roofFold(partial)
                val lower = entity.roofArmPitch(livePitch) - fold
                put("roof_elevation_01", MachineMesh.NodeMotion(rotation = Quaternionf().rotationX(lower * Mth.DEG_TO_RAD)))
                put("roof_elevation_02", MachineMesh.NodeMotion(rotation = Quaternionf().rotationX((livePitch - lower + fold * (.17f / 16f)) * Mth.DEG_TO_RAD)))
                val spin = if (fold > 0f || entity.isWreck) 0f else ((entity.tickCount % 20) + partial) * -18f
                put("roof_sensor", MachineMesh.NodeMotion(rotation = Quaternionf().rotationY(spin * Mth.DEG_TO_RAD)))
            } else put("vertical_axis", MachineMesh.NodeMotion(rotation = Quaternionf().rotationX(livePitch * Mth.DEG_TO_RAD)))
            for (wheel in FrvEntity.Wheel.entries) {
                val side = wheel.side
                val lift = entity.suspension(wheel, partial) - heave
                val axle = wheel.axle
                val arm = wheel.arm
                val direction = if (wheel.x > 0.0) 1f else -1f
                val lower = asin((lift / .90f).coerceIn(-1f, 1f)) * direction
                val upper = asin((lift / .81f).coerceIn(-1f, 1f)) * direction
                put("${side}_${axle}_translation", MachineMesh.NodeMotion(lift))
                if (wheel.front) put("${side}_${axle}_steering", MachineMesh.NodeMotion(
                    rotation = Quaternionf().rotationY(steering)))
                val rotationNode = "${side}_${axle}_rotation"
                put(rotationNode, MachineMesh.NodeMotion(rotation = Quaternionf().rotationX(entity.wheelSpin(wheel, partial))))
                if (entity.tireIsFlat(wheel)) flatWheels.add(rotationNode)
                put("${side}_${arm}_lower_wishbone", MachineMesh.NodeMotion(rotation = Quaternionf().rotationZ(lower)))
                put("${side}_${arm}_upper_wishbone", MachineMesh.NodeMotion(rotation = Quaternionf().rotationZ(upper)))
                put("${side}_${arm}_powercoupling", MachineMesh.NodeMotion(rotation = Quaternionf().rotationZ(lower)))
            }
        }
        val feedTime = entity.gunFeedTime(partial)
        // The round in transit remains on the belt until it enters the receiver.
        val visibleRounds = when {
            reload?.magazine == FrvGunHands.Magazine.NEW -> FrvEntity.BELT_CAPACITY
            feedTime >= 0f -> entity.gunAmmo + 1
            else -> entity.gunAmmo
        }
        val mc = Minecraft.getInstance()
        val gunner = mc.player?.takeIf { HmgClient.mountedFrv() === entity && mc.cameraEntity === it &&
            mc.options.cameraType.isFirstPerson && !ShaderPackCompat.shadowPass() }
        MachineMesh.drawFrv(pose, buffers, light, suspension, reloadTime, feedTime, visibleRounds,
            magazinePresent = reload?.magazine != FrvGunHands.Magazine.EMPTY, flatWheels = flatWheels,
            lightsOn = entity.lightsOn && !ShaderPackCompat.shadowPass(),
            flamer = entity.isFlamer, supply = entity.takeIf { it.isSupply }, partial = partial) { nodes ->
            if (gunner != null) handProfile?.draw(gunner, reloadTime, pose, buffers, light, nodes)
        }
        pose.popPose()
        super.render(entity, yaw, partial, pose, buffers, light)
    }
}

private fun smoothExhaust(value: Double): Double {
    val t = value.coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

class PelicanDeliveryRenderer(context: EntityRendererProvider.Context) : EntityRenderer<PelicanDeliveryEntity>(context) {
    // Left half of the atlas is the side profile, right half is the end-on glow.
    private val exhaustRender = RenderType.entityTranslucentEmissive(warpTexture("pelican_exhaust"))

    override fun shouldRender(entity: PelicanDeliveryEntity, frustum: net.minecraft.client.renderer.culling.Frustum,
                              x: Double, y: Double, z: Double): Boolean =
        entity.shouldRenderAtSqrDistance(entity.distanceToSqr(x, y, z))

    override fun getTextureLocation(entity: PelicanDeliveryEntity) = BeaconModel.WHITE

    override fun render(entity: PelicanDeliveryEntity, yaw: Float, partial: Float, pose: PoseStack,
                        buffers: MultiBufferSource, light: Int) {
        pose.pushPose()
        pose.mulPose(Axis.YP.rotationDegrees(-yaw))
        pose.mulPose(Axis.XP.rotationDegrees(entity.flightPitch(partial)))
        pose.mulPose(Axis.ZP.rotationDegrees(entity.flightRoll(partial)))
        if (entity.hasCargo) {
            pose.pushPose()
            pose.translate(0.0, -entity.cargoDrop, 0.0)
            MachineMesh.draw(if (entity.emancipatorCargo) "emancipator" else if (entity.patriotCargo) "patriot" else if (entity.stormCargo) "storm" else if (entity.bastionCargo) "bastion" else if (entity.flamerCargo) "frv_flamer" else if (entity.supplyCargo) "frv_supply" else "frv", if (entity.supplyCargo) "transport" else "", 0f, pose, buffers, light,
                hiddenNodeNames = setOf("gauge_red"))
            pose.popPose()
        }
        pose.mulPose(Axis.YP.rotationDegrees(180f))
        val tilt = entity.engineTilt(partial)
        MachineMesh.drawPelican(entity.clampTime(partial), tilt, entity.cannonAngles(partial), pose, buffers, light)
        if (!ShaderPackCompat.shadowPass()) renderExhaust(entity, partial, tilt, pose.last(), buffers)
        pose.popPose()
        super.render(entity, yaw, partial, pose, buffers, light)
    }

    private fun renderExhaust(entity: PelicanDeliveryEntity, partial: Float, tilt: Float, pose: PoseStack.Pose, buffers: MultiBufferSource) {
        val now = entity.level().gameTime + partial.toDouble()
        val hover = smoothExhaust((now - entity.hoverStart + 20) / 20)
        val departure = if (entity.departing) smoothExhaust((now - entity.departureStart) / 32) else 0.0
        val power = .88 + .15 * hover + .29 * departure
        val eye = Matrix4f(pose.pose()).invert().transformPosition(Vector3f())
        val camera = Vec3(eye.x.toDouble(), eye.y.toDouble(), eye.z.toDouble())
        val vertices = buffers.getBuffer(exhaustRender)
        val animation = entity.tickCount + partial.toDouble()
        for ((outlet, axis) in MachineMesh.pelicanExhausts(tilt)) {
            val toEye = camera.subtract(outlet).normalize()
            val cross = axis.cross(toEye)
            val right = if (cross.lengthSqr() < 1e-5) Vec3(1.0, 0.0, 0.0) else cross.normalize()
            val endOn = smoothExhaust((axis.dot(toEye) - .72) / .25)
            val phase = animation * .73 + outlet.x * 3.0
            val length = 2.4 * power * (1.0 + .034 * sin(phase))
            val width = .60 * (1.0 + .16 * (power - 1.0))
            drawExhaustPlume(vertices, pose, outlet, axis, right, length, width, phase, (1.0 - .87 * endOn).toFloat())
            if (endOn > 0.0) {
                val center = outlet.add(axis.scale(.12))
                drawExhaustEnd(vertices, pose, center, right.scale(width), toEye.cross(right).scale(width), endOn.toFloat())
            }
        }
    }

    private fun drawExhaustPlume(
        vertices: VertexConsumer, pose: PoseStack.Pose, outlet: Vec3, axis: Vec3, right: Vec3,
        length: Double, width: Double, phase: Double, alpha: Float
    ) {
        val side = right.scale(width)
        var previous = outlet
        var previousV = .5f / 256f
        for (section in 1..8) {
            val t = section / 8.0
            val drift = width * t * t * .20 * sin(phase - t * 7.0)
            val center = outlet.add(axis.scale(t * length)).add(right.scale(drift))
            val v = ((.5 + t * 255.0) / 256.0).toFloat()
            warpVertex(vertices, pose, previous.subtract(side), .5f / 256f, previousV, 0xffffff, alpha)
            warpVertex(vertices, pose, center.subtract(side), .5f / 256f, v, 0xffffff, alpha)
            warpVertex(vertices, pose, center.add(side), 127.5f / 256f, v, 0xffffff, alpha)
            warpVertex(vertices, pose, previous.add(side), 127.5f / 256f, previousV, 0xffffff, alpha)
            previous = center
            previousV = v
        }
    }

    private fun drawExhaustEnd(
        vertices: VertexConsumer, pose: PoseStack.Pose, center: Vec3, side: Vec3, up: Vec3, alpha: Float
    ) {
        warpVertex(vertices, pose, center.subtract(side).subtract(up), 128.5f / 256f, .5f / 256f, 0xffffff, alpha)
        warpVertex(vertices, pose, center.add(side).subtract(up), 255.5f / 256f, .5f / 256f, 0xffffff, alpha)
        warpVertex(vertices, pose, center.add(side).add(up), 255.5f / 256f, 255.5f / 256f, 0xffffff, alpha)
        warpVertex(vertices, pose, center.subtract(side).add(up), 128.5f / 256f, 255.5f / 256f, 0xffffff, alpha)
    }
}

@Mod.EventBusSubscriber(modid = MOD_ID, value = [Dist.CLIENT])
object PelicanDeliveryEffects {
    private class FlightEffects {
        var arrival: FlightSound? = null
        var departure: FlightSound? = null
        var lastPosition: Vec3? = null
    }

    private val flights = WeakHashMap<PelicanDeliveryEntity, FlightEffects>()

    @SubscribeEvent
    fun tick(event: net.minecraftforge.event.TickEvent.ClientTickEvent) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return
        val client = Minecraft.getInstance()
        val level = client.level
        val manager = client.soundManager
        flights.entries.removeIf { (entity, effects) ->
            if (entity.level() !== level) {
                effects.arrival?.let(manager::stop)
                effects.departure?.let(manager::stop)
            }
            entity.isRemoved || entity.level() !== level
        }
        if (level == null || client.isPaused) return
        val camera = client.gameRenderer.mainCamera.position
        for (entity in level.entitiesForRendering()) {
            if (entity !is PelicanDeliveryEntity) continue
            val effects = flights.getOrPut(entity) { FlightEffects() }
            val pos = entity.position()
            val previous = effects.lastPosition
            effects.lastPosition = pos
            val distanceSquared = pos.distanceToSqr(camera)
            val now = level.gameTime
            val age = now - entity.flightStart
            val nearCue = PelicanDeliveryEntity.APPROACH_CUE_TICKS.toLong()
            if (effects.arrival == null && !entity.departing && age >= nearCue && now < entity.hoverStart) {
                effects.arrival = FlightSound(entity, "pelican_arrive", .355f, departingCue = false).also(manager::play)
            }
            if (effects.departure == null && entity.departing && now - entity.departureStart in 0L..20L) {
                effects.departure = FlightSound(entity, "pelican_depart", .708f, departingCue = true).also(manager::play)
            }
            if (distanceSquared <= 144.0 * 144.0) {
                emitSmoke(client, entity, previous, pos, distanceSquared <= 72.0 * 72.0)
            }
        }
    }

    private fun emitSmoke(client: Minecraft, aircraft: PelicanDeliveryEntity, previous: Vec3?, pos: Vec3, near: Boolean) {
        val setting = client.options.particles().get()
        if (setting == ParticleStatus.MINIMAL) return
        val detailed = near && setting == ParticleStatus.ALL
        if (!detailed && aircraft.tickCount % 2 != 0) return

        val yaw = -aircraft.yRot * Mth.DEG_TO_RAD
        val pitch = -aircraft.flightPitch(0f) * Mth.DEG_TO_RAD
        val roll = -aircraft.flightRoll(0f) * Mth.DEG_TO_RAD
        val movement = previous?.let(pos::subtract)?.takeIf { it.lengthSqr() < 36.0 } ?: Vec3.ZERO
        val random = aircraft.level().random
        val count = if (detailed && movement.lengthSqr() > 1.0) 2 else 1
        for ((socket, exhaust) in MachineMesh.pelicanExhausts(aircraft.engineTilt(0f))) {
            val offset = socket.yRot(Mth.PI).zRot(roll).xRot(pitch).yRot(yaw)
            val axis = exhaust.yRot(Mth.PI).zRot(roll).xRot(pitch).yRot(yaw)
            for (sample in 0 until count) {
                val spread = Vec3(random.nextDouble() - .5, 0.0, random.nextDouble() - .5)
                val origin = pos.add(offset).subtract(movement.scale(sample.toDouble() / count))
                    .add(axis.scale(1.55 + random.nextDouble() * .30)).add(spread.scale(.40))
                val drift = axis.scale(.24 + random.nextDouble() * .13)
                    .add(movement.scale(.07)).add(spread.scale(.18))
                client.particleEngine.createParticle(ParticleTypes.CLOUD,
                    origin.x, origin.y, origin.z, drift.x, drift.y, drift.z)?.let {
                    val shade = .66f + random.nextFloat() * .16f
                    it.setColor(shade, shade, shade)
                    it.scale(1.7f + random.nextFloat() * .55f)
                    it.lifetime = 18 + random.nextInt(11)
                }
            }
        }
    }

    private class FlightSound(
        private val aircraft: PelicanDeliveryEntity, cue: String,
        private val initialVolume: Float, private val departingCue: Boolean
    ) : AbstractTickableSoundInstance(
        ModSounds.EVENTS.getValue(cue).get(), SoundSource.NEUTRAL, RandomSource.create()
    ) {
        private var lastStep = Vec3.ZERO

        init {
            volume = initialVolume
            pitch = 1f
            x = aircraft.x
            y = aircraft.y
            z = aircraft.z
        }

        override fun tick() {
            val level = Minecraft.getInstance().level
            if (level == null || aircraft.level() !== level || aircraft.isRemoved && !departingCue) {
                stop()
                return
            }
            if (aircraft.isRemoved) {
                // Let the recorded fly-away tail finish beyond the visible route.
                x += lastStep.x
                y += lastStep.y
                z += lastStep.z
            } else {
                val next = aircraft.position()
                val step = next.subtract(x, y, z)
                lastStep = lastStep.lerp(step, .4)
                x = next.x
                y = next.y
                z = next.z
            }
            if (!departingCue && aircraft.departing) {
                val fade = ((level.gameTime - aircraft.departureStart) / 60f).coerceIn(0f, 1f)
                volume = initialVolume * (1f - fade)
                if (fade == 1f) stop()
            }
        }
    }
}
