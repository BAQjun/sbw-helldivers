package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.asset.FrvGunReload
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.PlayerModelPart
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

internal object FrvGunHands {
    enum class Magazine { OLD, EMPTY, NEW }
    data class ReloadFrame(val lift: Float, val magazine: Magazine)

    private data class Key(val group: String, val time: Float, val left: String, val right: String,
                           val lift: Float, val magazine: Magazine)
    private data class Hand(val anchor: String, val rotationAnchor: String, val offset: Vector3f,
                            val rotation: Quaternionf)
    private data class Pose(val key: Key, val left: Hand, val right: Hand)
    private data class Interval(val from: Pose, val to: Pose, val weight: Float, val current: Pose)

    private val timeline = FrvGunReload.frames.map { key ->
        Key(key["group"].asString, key["time"].asFloat, key["left"].asString, key["right"].asString,
            key["raiseFraction"].asFloat,
            Magazine.valueOf(key["magazine"].asString.uppercase(java.util.Locale.ROOT)))
    }

    private val handAnchors = timeline.flatMap { listOf(it.left, it.right) }.toSet()

    class Profile(group: (String) -> ShieldPoseSettings.Values) {
        private val keys = timeline.map { key ->
            val values = group(key.group)
            fun hand(side: String, anchor: String): Hand {
                val binding = values.text(side + "Anchor")?.takeIf(handAnchors::contains)
                return Hand(binding ?: anchor, binding ?: "vertical_axis", values.vector(side + "Position"),
                    ShieldPoseSettings.rotation(values.vector(side + "Rotation")))
            }
            Pose(key, hand("left", key.left), hand("right", key.right))
        }

        private fun interval(time: Float): Interval {
            val i = keys.indexOfFirst { it.key.time >= time }.let { if (it < 0) keys.lastIndex else it }
            val from = keys[(i - 1).coerceAtLeast(0)]
            val to = keys[i]
            val progress = if (from === to) 0f else ((time - from.key.time) / (to.key.time - from.key.time)).coerceIn(0f, 1f)
            return Interval(from, to, progress * progress * (3f - 2f * progress), if (time >= to.key.time) to else from)
        }

        fun reload(time: Float): ReloadFrame {
            val (from, to, weight, current) = interval(time)
            return ReloadFrame(Mth.lerp(weight, from.key.lift, to.key.lift), current.key.magazine)
        }

        fun draw(player: LocalPlayer, time: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int,
                 node: (String) -> Matrix4f?) {
            val gun = node("vertical_axis") ?: return
            val renderer = Minecraft.getInstance().entityRenderDispatcher.getRenderer(player) as? PlayerRenderer ?: return
            val (from, to, blend) = interval(time)
            val gunRotation = gun.getNormalizedRotation(Quaternionf())
            val texture = renderer.getTextureLocation(player)
            fun position(hand: Hand): Vector3f =
                (node(hand.anchor) ?: gun).transformPosition(hand.offset, Vector3f())

            fun orientation(hand: Hand): Quaternionf {
                val anchorRotation = if (hand.rotationAnchor == "vertical_axis") {
                    Quaternionf(gunRotation)
                } else {
                    (node(hand.rotationAnchor) ?: gun).getNormalizedRotation(Quaternionf())
                }
                return anchorRotation.mul(hand.rotation)
            }

            fun arm(left: Boolean, first: Hand, last: Hand) {
                val wrist = position(first).lerp(position(last), blend)
                val rotation = orientation(first).slerp(orientation(last), blend)
                val model = renderer.model
                pose.pushPose()
                pose.translate(wrist.x, wrist.y, wrist.z)
                pose.mulPose(rotation)
                // Vanilla player arms extend down the model's positive Y axis.
                val width = if (player.skin.model() == PlayerSkin.Model.SLIM) .03125f else .0625f
                pose.translate(if (left) -width else width, -.5625f, 0f)
                C4Visual.drawArmPart(if (left) model.leftArm else model.rightArm, pose, buffers,
                    RenderType.entitySolid(texture), light)
                if (player.isModelPartShown(if (left) PlayerModelPart.LEFT_SLEEVE else PlayerModelPart.RIGHT_SLEEVE)) {
                    C4Visual.drawArmPart(if (left) model.leftSleeve else model.rightSleeve, pose, buffers,
                        RenderType.entityTranslucent(texture), light)
                }
                pose.popPose()
            }
            arm(true, from.left, to.left)
            arm(false, from.right, to.right)
        }
    }
}
