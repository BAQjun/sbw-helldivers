package com.example.sbwhelldiver.client

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.item.Item
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/** Blends the shield carrier into the gun renderer's live first-person left arm. */
object DirectionalShieldArmBlend {
    private const val TRANSITION_TICKS = 4.0

    internal enum class ReloadPhase { IDLE, HANDLING, RETURN }

    private class ArmPose(val matrix: Matrix4f, val includesArmPivot: Boolean)

    private class HandBasis(pose: PoseStack) {
        val view = Matrix4f(pose.last().pose())
        val normal = Matrix3f(pose.last().normal())
        val inverse = Matrix4f(view).invert()
    }

    private class Frame(
        val player: LocalPlayer,
        val weight: Float,
        val basis: HandBasis?,
        val hideMissingNativeArm: Boolean,
        val followsReload: Boolean,
        val returnPose: ArmPose?
    ) {
        var taczPass = false
        var gunArm: ArmPose? = returnPose
        var nativeArmDrawn = false
    }

    private var frame: Frame? = null
    private var lastPlayer: LocalPlayer? = null
    private var lastTime = Double.NaN
    private var lastGun: Item? = null
    private var lastSlot = -1
    private var weight = 0f
    private var returning = false
    private var lastReloadPose: ArmPose? = null

    @JvmStatic
    fun begin(player: LocalPlayer, partial: Float, pose: PoseStack) {
        frame = null
        val ballistic = BallisticShieldVisual.ballisticInspect
        if (!BallisticShieldVisual.blendsDirectionalGunArm(player)) {
            lastPlayer = null
            lastGun = null
            lastReloadPose = null
            if (ballistic != null) {
                val weight = ballistic.gunArm
                val basis = if (weight > 0f && weight < 1f) HandBasis(pose) else null
                frame = Frame(player, weight, basis, true, false, null)
            }
            return
        }

        val now = player.level().gameTime + partial.toDouble()
        val gun = player.mainHandItem.item
        val slot = player.inventory.selected
        val reset = player !== lastPlayer || gun !== lastGun || slot != lastSlot || now < lastTime
        if (reset) {
            returning = false
            lastReloadPose = null
        }
        val sprinting = player.isSprinting
        val phase = DirectionalShieldVisual.reloadArmPhase(player, partial)
        when (phase) {
            ReloadPhase.IDLE -> returning = false
            ReloadPhase.RETURN -> returning = true
            ReloadPhase.HANDLING -> Unit
        }
        val followsReload = phase == ReloadPhase.HANDLING && !returning
        val inspecting = BallisticShieldVisual.directionalInspect(player)
        val useGunArm = inspecting || sprinting || followsReload
        if (reset) {
            weight = if (useGunArm) 1f else 0f
        } else {
            val step = ((now - lastTime).coerceAtMost(2.0) / TRANSITION_TICKS).toFloat()
            weight = (weight + if (useGunArm) step else -step).coerceIn(0f, 1f)
        }
        lastPlayer = player
        lastGun = gun
        lastSlot = slot
        lastTime = now
        if (weight == 0f || (useGunArm && !followsReload)) lastReloadPose = null

        val eased = weight * weight * (3f - 2f * weight)
        val returnPose = if (useGunArm) null else lastReloadPose
        val capture = followsReload || returnPose != null || (eased > 0f && eased < 1f)
        frame = Frame(player, eased, if (capture) HandBasis(pose) else null, sprinting || inspecting, followsReload, returnPose)
    }

    @JvmStatic
    fun end() {
        frame = null
    }

    @JvmStatic
    fun taczPass(player: LocalPlayer, active: Boolean) {
        frame?.takeIf { it.player === player }?.taczPass = active
    }

    @JvmStatic
    fun replaceTaczArm(player: LocalPlayer, pose: PoseStack): Boolean {
        val current = frame?.takeIf { it.player === player && it.taczPass } ?: return false
        return replaceNativeArm(current, pose.last().pose(), includesArmPivot = false)
    }

    @JvmStatic
    fun drawsNativeTaczArm(player: LocalPlayer): Boolean =
        frame?.let { it.player === player && it.taczPass && it.nativeArmDrawn } == true

    internal fun replaceSuperbArm(player: LocalPlayer, arm: Matrix4f): Boolean {
        val current = frame?.takeIf { it.player === player } ?: return false
        return replaceNativeArm(current, arm, includesArmPivot = true)
    }

    private fun replaceNativeArm(current: Frame, arm: Matrix4f, includesArmPivot: Boolean): Boolean {
        // Keep the last reload pose fixed through the hand-off, even if the gun now animates a grip.
        if (current.returnPose != null) return true
        current.basis?.let {
            val sampled = ArmPose(Matrix4f(it.inverse).mul(arm), includesArmPivot)
            current.gunArm = sampled
            if (current.followsReload) lastReloadPose = sampled
        }
        if (current.weight >= 1f) {
            current.nativeArmDrawn = true
            return false
        }
        return true
    }

    internal fun useNativeArmOnly(player: LocalPlayer): Boolean {
        val current = frame?.takeIf { it.player === player } ?: return false
        // Some first-person animations omit the left arm completely.
        return current.nativeArmDrawn || (current.hideMissingNativeArm && current.weight >= 1f)
    }

    /** Both endpoints are relative to the hand pass, so bob and recoil stay in their own spaces. */
    internal fun apply(player: LocalPlayer, pose: PoseStack, arm: ModelPart) {
        val current = frame?.takeIf { it.player === player && it.weight > 0f } ?: return
        val basis = current.basis ?: return
        val sampled = current.gunArm ?: return
        val gunArm = Matrix4f(sampled.matrix)
        if (sampled.includesArmPivot) {
            // SBW supplies the complete arm transform; renderLeftHand will apply its own pivot.
            val pivot = arm.initialPose
            gunArm.rotateZ(.1f).translate(-pivot.x / 16f, -pivot.y / 16f, -pivot.z / 16f)
        }
        val carrier = Matrix4f(basis.inverse).mul(pose.last().pose())
        val offset = carrier.getTranslation(Vector3f()).lerp(gunArm.getTranslation(Vector3f()), current.weight)
        val rotation = carrier.getUnnormalizedRotation(Quaternionf())
            .normalize().slerp(gunArm.getUnnormalizedRotation(Quaternionf()).normalize(), current.weight)
        val scale = carrier.getScale(Vector3f()).lerp(gunArm.getScale(Vector3f()), current.weight)
        pose.last().pose().set(basis.view)
        pose.last().normal().set(basis.normal)
        pose.translate(offset.x, offset.y, offset.z)
        pose.mulPose(rotation)
        pose.scale(scale.x, scale.y, scale.z)
    }
}
