package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.item.C4Loadout
import org.joml.Vector3f
import kotlin.math.roundToInt

internal object C4PoseSettings {
    data class Grip(val position: Vector3f, val rotation: Vector3f) {
        fun blend(other: Grip, t: Float) =
            Grip(Vector3f(position).lerp(other.position, t), Vector3f(rotation).lerp(other.rotation, t))
    }

    data class Mount(val position: Vector3f, val rotation: Vector3f, val scale: Float)

    data class Frame(val left: Grip, val right: Grip) {
        fun blend(other: Frame, t: Float) = Frame(left.blend(other.left, t), right.blend(other.right, t))
    }

    class Clip(values: ShieldPoseSettings.Values, maxTicks: Int, start: Frame? = null, end: Frame? = null) {
        private val duration = (values.number("duration") * 20f).coerceIn(1f, maxTicks.toFloat())
        val ticks = duration.roundToInt()
        private val midpoint = values.number("middleTime").coerceIn(.05f, .95f)
        val startFrame = start ?: frame(values, "start")
        private val middle = frame(values, "middle")
        val endFrame = end ?: frame(values, "end")

        fun at(elapsed: Float, durationTicks: Float = duration): Frame {
            val t = elapsed / durationTicks
            if (t <= 0f) return startFrame
            if (t >= 1f) return endFrame
            return if (t <= midpoint) startFrame.blend(middle, smooth(t / midpoint))
            else middle.blend(endFrame, smooth((t - midpoint) / (1f - midpoint)))
        }

        private fun smooth(t: Float) = t * t * (3f - 2f * t)

        private fun frame(values: ShieldPoseSettings.Values, name: String) = Frame(
            Grip(values.vector(name + "LeftPosition"), values.vector(name + "LeftRotation")),
            Grip(values.vector(name + "RightPosition"), values.vector(name + "RightRotation"))
        )
    }

    class Profile(group: (String) -> ShieldPoseSettings.Values) {
        val idle = Clip(group("c4Idle"), 1)
        private val throwClip = Clip(group("c4Throw"), C4Loadout.Action.THROW.ticks)
        private val clips = C4Loadout.Action.entries.associateWith { action ->
            when (action) {
                C4Loadout.Action.THROW, C4Loadout.Action.THROW_HOLD -> throwClip
                C4Loadout.Action.RECOVER -> Clip(group("c4Recover"), action.ticks, throwClip.endFrame, idle.startFrame)
                C4Loadout.Action.RELOAD -> Clip(group("c4Reload"), action.ticks, idle.startFrame)
                else -> {
                    val name = action.name.lowercase().replaceFirstChar(Char::uppercaseChar)
                    Clip(group("c4" + name), action.ticks)
                }
            }
        }
        private val mounts = group("c4Mount")
        val leftMount = Mount(mounts.vector("leftPosition"), mounts.vector("leftRotation"),
            mounts.number("leftScale").coerceIn(.5f, 3f))
        val rightMount = Mount(mounts.vector("rightPosition"), mounts.vector("rightRotation"),
            mounts.number("rightScale").coerceIn(.5f, 3f))

        fun clip(action: C4Loadout.Action) = clips.getValue(action)
    }
}
