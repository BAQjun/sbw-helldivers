package com.example.sbwhelldiver.client

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.mojang.logging.LogUtils
import net.minecraft.client.Minecraft
import org.joml.Quaternionf
import org.joml.Vector3f
import java.nio.file.Files
import java.nio.file.NoSuchFileException

internal object ShieldPoseSettings {
    private const val FILE = "sbw_helldiver-shield-poses.json"
    private const val DEFAULTS = "/assets/sbw_helldiver/helldivers/shield_pose_defaults.json"
    private val logger = LogUtils.getLogger()

    class GunPose(values: Values) {
        val idlePosition = values.vector("idlePosition")
        val raisedPosition = values.vector("raisedPosition")
        val idleRotation = values.vector("idleRotation")
        val raisedRotation = values.vector("raisedRotation")
        val armOffset = values.vector("armOffset").div(16f)
        val idleArmScale = values.number("armScale", 0).coerceIn(.25f, 2f)
        val raisedArmScale = values.number("armScale", 1).coerceIn(.25f, 2f)
        val armRotation = Quaternionf()
            .rotationTo(Vector3f(0f, 1f, 0f), values.vector("armDirection").normalize())
            .rotateY(Math.toRadians(values.number("armTwist").toDouble()).toFloat())
        val armDepth = armRotation.transform(Vector3f(1f, 0f, 0f)).let { side ->
            val wrist = armRotation.transform(Vector3f(0f, 1f, 0f))
            val thickness = armRotation.transform(Vector3f(0f, 0f, 1f))
            .141f * (kotlin.math.abs(side.z) + kotlin.math.abs(thickness.z)) - .0625f * wrist.z
        }
    }

    class WornPose(values: Values) {
        val idleArm = values.vector("idleArm")
        val raisedArm = values.vector("raisedArm")
        val idleGrip = values.vector("idleGrip")
        val raisedGrip = values.vector("raisedGrip")
        val idleMount = mount(idleArm, values.vector("idleShield"))
        val raisedMount = mount(raisedArm, values.vector("raisedShield"))

        private fun mount(arm: Vector3f, angles: Vector3f): Quaternionf =
            Quaternionf().rotationZYX(arm.z, arm.y, arm.x).conjugate().mul(rotation(angles, 0f, true))
    }

    class DirectionalWornPose(values: Values) {
        val idleArm = values.vector("idleArm")
        val raisedArm = values.vector("raisedArm")
        val emitter = EmitterPose(values)
    }

    class EmitterPose(val offset: Vector3f, val rotation: Quaternionf) {
        constructor(values: Values) : this(values.vector("offset"), rotation(values.vector("rotation")))
    }

    class BashPose(values: Values) {
        val duration = values.number("duration").coerceIn(.25f, 1.25f)
        val cameraShake = values.number("cameraShake").coerceIn(0f, 2f)
        val firstWindupPosition = values.vector("firstWindupPosition")
        val firstStrikePosition = values.vector("firstStrikePosition")
        val firstWindupRotation = values.vector("firstWindupRotation")
        val firstStrikeRotation = values.vector("firstStrikeRotation")
        val thirdWindupPosition = values.vector("thirdWindupPosition")
        val thirdStrikePosition = values.vector("thirdStrikePosition")
        val thirdWindupRotation = radians(values.vector("thirdWindupRotation"))
        val thirdStrikeRotation = radians(values.vector("thirdStrikeRotation"))

        private fun radians(degrees: Vector3f) = degrees.mul((Math.PI / 180).toFloat())
    }

    class SiloTransform(val position: Vector3f, val rotation: Vector3f) {
        constructor(values: Values, part: String = "") : this(
            values.vector(if (part.isEmpty()) "position" else part + "Position"),
            values.vector(if (part.isEmpty()) "rotation" else part + "Rotation"),
        )
    }

    class SiloAction(values: Values) {
        val whole = SiloTransform(values)
        val device = SiloTransform(values, "device")
        val support = SiloTransform(values, "support")
        val main = SiloTransform(values, "main")
    }

    class SiloPose(group: (String) -> Values) {
        private val idle = SiloAction(group("siloIdle"))
        private val aim = SiloAction(group("siloAim"))
        private val sprint = SiloAction(group("siloSprint"))
        private val draw = SiloAction(group("siloDraw"))
        private val recoil = SiloAction(group("siloRecoil"))
        private val grip = group("siloGrip")
        val aimDuration = duration(group("siloAim"), "duration")
        val lowerDuration = duration(group("siloAim"), "returnDuration")
        val drawDuration = duration(group("siloDraw"), "duration")
        val sprintDuration = duration(group("siloSprint"), "duration")
        val recoilDuration = duration(group("siloRecoil"), "duration")
        val mainGrip = SiloTransform(grip, "main")
        val supportGrip = SiloTransform(grip, "support")
        val deviceGrip = SiloTransform(grip, "device")
        val scale = grip.number("scale").coerceIn(.4f, 2f)

        fun sample(aimAmount: Float, drawAmount: Float, recoilAmount: Float, sprintAmount: Float,
                   part: (SiloAction) -> SiloTransform, base: SiloTransform? = null): SiloTransform {
            val from = part(idle)
            val to = part(aim)
            val running = part(sprint)
            val drawOffset = part(draw)
            val recoilOffset = part(recoil)
            val position = Vector3f(from.position).lerp(running.position, sprintAmount).lerp(to.position, aimAmount)
                .fma(drawAmount, drawOffset.position).fma(recoilAmount, recoilOffset.position)
            val rotation = Vector3f(from.rotation).lerp(running.rotation, sprintAmount).lerp(to.rotation, aimAmount)
                .fma(drawAmount, drawOffset.rotation).fma(recoilAmount, recoilOffset.rotation)
            if (base != null) {
                position.add(base.position)
                rotation.add(base.rotation)
            }
            return SiloTransform(position, rotation)
        }

        private fun duration(values: Values, key: String) = values.number(key).coerceIn(.05f, 2f)
    }

    class FrvPassengerPose(values: Values) {
        val seatedLift = values.number("seatedLift").coerceIn(-.30f, .40f)
        val leaningLift = values.number("leaningLift").coerceIn(-.30f, .40f)
    }

    @JvmStatic
    fun frvPassengerLift(lean: Float): Float {
        val pose = get().frvPassenger
        return pose.seatedLift + (pose.leaningLift - pose.seatedLift) * lean
    }

    class Profile(private val overrides: JsonObject, private val defaults: JsonObject) {
        private fun group(name: String) = Values(overrides.getAsJsonObject(name), defaults.getAsJsonObject(name))
        val c4 = C4PoseSettings.Profile(::group)
        val stimIdle = C4PoseSettings.Clip(group("stimIdle"), 1).startFrame
        val stimInject = C4PoseSettings.Clip(group("stimInject"), 30)
        val stimMount = group("stimMount").let {
            C4PoseSettings.Mount(it.vector("rightPosition"), it.vector("rightRotation"), it.number("rightScale").coerceIn(.5f, 3f))
        }
        val silo = SiloPose(::group)
        val frvGun = FrvGunHands.Profile(::group)
        val frvPassenger = FrvPassengerPose(group("frvPassenger"))
        val ballisticFirst = GunPose(group("ballisticFirst"))
        val ballisticBash = BashPose(group("ballisticBash"))
        val directionalGun = GunPose(group("directionalGun"))
        private val directionalEmitter = EmitterPose(group("directionalEmitter"))
        val ballisticThird = WornPose(group("ballisticThird"))
        val directionalThird = DirectionalWornPose(group("directionalThird"))
        private val wideFirst = wideEmitter("directionalEmitterWide", "directionalEmitter", directionalEmitter)
        private val wideThird = wideEmitter("directionalThirdEmitterWide", "directionalThird", directionalThird.emitter)

        fun directionalEmitter(slim: Boolean, firstPerson: Boolean): EmitterPose =
            if (firstPerson) {
                if (slim) directionalEmitter else wideFirst
            } else {
                if (slim) directionalThird.emitter else wideThird
            }

        private fun wideEmitter(name: String, slimName: String, slim: EmitterPose): EmitterPose {
            val values = group(name)
            val legacy = overrides.getAsJsonObject(slimName)
            // A slim-only override keeps its original relative mount when used with classic arms.
            val offset = values.overrideVector("offset") ?: if (legacy?.has("offset") == true) {
                Vector3f(slim.offset).add(1f / 16f, 0f, 0f)
            } else {
                values.vector("offset")
            }
            val mount = values.overrideVector("rotation")?.let { rotation(it) }
                ?: if (legacy?.has("rotation") == true) slim.rotation else rotation(values.vector("rotation"))
            return EmitterPose(offset, mount)
        }
    }

    class Values(private val overrides: JsonObject?, private val defaults: JsonObject) {
        fun number(name: String, index: Int? = null): Float {
            val value = overrides?.get(name) ?: defaults.get(name)
            return (index?.let { value.asJsonArray[it] } ?: value).asFloat.also {
                require(it.isFinite() && kotlin.math.abs(it) <= 1024f) { "Invalid pose value: $name" }
            }
        }

        fun text(name: String): String? =
            ((overrides?.get(name) ?: defaults.get(name)) as? JsonPrimitive)
                ?.takeIf { it.isString }?.asString

        fun overrideVector(name: String): Vector3f? =
            if (overrides?.has(name) == true) vector(name) else null

        fun vector(name: String) = Vector3f(number(name, 0), number(name, 1), number(name, 2)).also {
            if (name == "armDirection") {
                require(it.lengthSquared() > .000001f) { "Zero direction: $name" }
            }
        }
    }

    // View poses apply yaw before roll. Worn shields retain the original Z then Y mounting order.
    fun rotation(angles: Vector3f, extraRoll: Float = 0f, worn: Boolean = false): Quaternionf {
        val x = Math.toRadians(angles.x.toDouble()).toFloat()
        val y = Math.toRadians(angles.y.toDouble()).toFloat()
        val z = Math.toRadians((angles.z + extraRoll).toDouble()).toFloat()
        return if (worn) Quaternionf().rotationZ(z).rotateY(y).rotateX(x)
        else Quaternionf().rotationY(y).rotateZ(z).rotateX(x)
    }

    private val defaults by lazy {
        checkNotNull(javaClass.getResourceAsStream(DEFAULTS)).bufferedReader(Charsets.UTF_8).use {
            JsonParser.parseReader(it).asJsonObject
        }
    }
    private val original by lazy { Profile(JsonObject(), defaults) }
    private val path by lazy {
        Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve(FILE).toAbsolutePath().normalize()
    }
    private var profile: Profile? = null
    private var appliedContents: String? = null
    private var loadFailed = false
    private var nextCheck: Long? = null

    // Render calls reuse the parsed values. Only check for editor saves twice a second.
    fun get(): Profile {
        val now = System.nanoTime()
        if (nextCheck?.let { now - it < 0 } == true) return profile ?: original
        nextCheck = now + 500_000_000L
        try {
            val contents = try {
                Files.readString(path, Charsets.UTF_8)
            } catch (_: NoSuchFileException) {
                null
            }
            if (contents != appliedContents) {
                profile = contents?.let { Profile(JsonParser.parseString(it).asJsonObject, defaults) }
                appliedContents = contents
                if (contents != null) logger.info("Applied shield pose settings from {}", path)
            }
            loadFailed = false
        } catch (error: Exception) {
            if (!loadFailed) logger.warn("Unable to reload shield pose settings from $path", error)
            loadFailed = true
        }
        return profile ?: original
    }
}
