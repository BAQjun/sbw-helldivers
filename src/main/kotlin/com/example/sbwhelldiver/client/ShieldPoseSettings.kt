package com.example.sbwhelldiver.client

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.logging.LogUtils
import net.minecraft.client.Minecraft
import org.joml.Matrix3f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.nio.file.Files
import java.nio.file.attribute.FileTime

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

    class HandPose(values: Values) {
        val idlePosition = values.vector("idlePosition")
        val raisedPosition = values.vector("raisedPosition")
        val armOffset = values.vector("armOffset").div(16f)
        val idleRotation = forearmRotation(values, "idleWrist", "idleOutward")
        val raisedRotation = forearmRotation(values, "raisedWrist", "raisedOutward")

        private fun forearmRotation(values: Values, wrist: String, emitter: String): Quaternionf {
            val alongArm = values.vector(wrist).normalize()
            val outward = values.vector(emitter)
            outward.fma(-outward.dot(alongArm), alongArm)
            require(outward.lengthSquared() > .000001f) { "Wrist and emitter directions must differ" }
            outward.normalize()
            return Quaternionf().setFromNormalized(
                Matrix3f().setColumn(0, outward).setColumn(1, alongArm).setColumn(2, Vector3f(outward).cross(alongArm))
            )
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

    class EmitterPose(values: Values) {
        val offset = values.vector("offset")
        val rotation = rotation(values.vector("rotation"))
    }

    class Profile(private val overrides: JsonObject, private val defaults: JsonObject) {
        private fun group(name: String) = Values(overrides.getAsJsonObject(name), defaults.getAsJsonObject(name))
        val ballisticFirst = GunPose(group("ballisticFirst"))
        val directionalGun = GunPose(group("directionalGun"))
        val directionalHand = HandPose(group("directionalHand"))
        val directionalEmitter = EmitterPose(group("directionalEmitter"))
        val ballisticThird = WornPose(group("ballisticThird"))
    }

    class Values(private val overrides: JsonObject?, private val defaults: JsonObject) {
        fun number(name: String, index: Int? = null): Float {
            val value = overrides?.get(name) ?: defaults.get(name)
            return (index?.let { value.asJsonArray[it] } ?: value).asFloat.also {
                require(it.isFinite() && kotlin.math.abs(it) <= 1024f) { "Invalid pose value: $name" }
            }
        }

        fun vector(name: String) = Vector3f(number(name, 0), number(name, 1), number(name, 2)).also {
            if (name.endsWith("Wrist") || name.endsWith("Outward") || name == "armDirection") {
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
    private val path by lazy { Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve(FILE) }
    private var profile: Profile? = null
    private var stamp: FileTime? = null
    private var checked = false
    private var nextCheck: Long? = null

    // Render calls reuse the parsed values. Only check for editor saves twice a second.
    fun get(): Profile {
        val now = System.nanoTime()
        if (nextCheck?.let { now - it < 0 } == true) return profile ?: original
        nextCheck = now + 500_000_000L
        try {
            val modified = if (Files.isRegularFile(path)) Files.getLastModifiedTime(path) else null
            if (!checked || modified != stamp) {
                checked = true
                stamp = modified
                profile = if (modified == null) null else Files.newBufferedReader(path, Charsets.UTF_8).use {
                    Profile(JsonParser.parseReader(it).asJsonObject, defaults)
                }
            }
        } catch (error: Exception) {
            logger.warn("Unable to reload the shield pose settings; keeping the previous pose", error)
        }
        return profile ?: original
    }
}
