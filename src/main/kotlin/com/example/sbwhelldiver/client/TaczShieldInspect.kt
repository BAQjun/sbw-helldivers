package com.example.sbwhelldiver.client

import com.example.sbwhelldiver.item.BallisticShield
import com.example.sbwhelldiver.item.DirectionalShield
import com.tacz.guns.api.TimelessAPI
import com.tacz.guns.api.client.animation.ObjectAnimationRunner
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
import com.tacz.guns.api.item.IGun
import com.tacz.guns.client.animation.statemachine.GunAnimationStateContext
import com.tacz.guns.client.gameplay.LocalPlayerInspect
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item

internal object TaczShieldInspect {
    private const val STOW_TICKS = 7
    private const val HAND_TICKS = 4
    private const val PREPARE_TICKS = STOW_TICKS + HAND_TICKS

    data class BallisticPose(val stowed: Float, val gunArm: Float)

    private class Inspection(
        val player: LocalPlayer,
        val slot: Int,
        val gunId: ResourceLocation,
        val shield: Item,
        val machine: AnimationStateMachine<GunAnimationStateContext>,
        val ballistic: Boolean,
        val started: Long,
        var pending: LocalPlayerInspect?
    ) {
        var before = emptyMap<Int, ObjectAnimationRunner>()
        var tracks = emptyMap<Int, ObjectAnimationRunner>()
        var hidesCrosshair = false
        var recording = false
        var released: Long? = null

        fun currentTracks(): Map<Int, ObjectAnimationRunner> {
            val controller = machine.animationController
            return (controller.updatingTrackArray ?: emptyList<Int>()).mapNotNull { track ->
                val runner = controller.getAnimation(track) ?: return@mapNotNull null
                track to (runner.transitionTo ?: runner)
            }.toMap()
        }

        fun isPlaying(): Boolean {
            val hidden = machine.context?.shouldHideCrossHair() == true
            if (hidesCrosshair && hidden) return true
            val controller = machine.animationController
            return tracks.any { (track, inspect) ->
                val runner = controller.getAnimation(track) ?: return@any false
                val active = runner.transitionTo ?: runner
                active === inspect && !active.isStopped && !active.isHolding
            }
        }
    }

    private var inspection: Inspection? = null

    private fun current(player: LocalPlayer?): Inspection? {
        val state = inspection ?: return null
        if (player != null && player === state.player && player.isAlive && !player.isSpectator && !player.isPassenger &&
            player.inventory.selected == state.slot && player.offhandItem.item == state.shield &&
            !player.offhandItem.isEmpty &&
            (player.mainHandItem.item as? IGun)?.getGunId(player.mainHandItem) == state.gunId) return state
        inspection = null
        return null
    }

    /** Called at the actual TaCZ action, so keyboard, controller and gun packs use the same route. */
    @JvmStatic
    fun defer(player: LocalPlayer, action: LocalPlayerInspect): Boolean {
        val active = current(player)
        if (active != null) return !active.recording
        if (!Minecraft.getInstance().options.cameraType.isFirstPerson || player.isSpectator || player.isPassenger ||
            player.isInvisible || !player.isAlive) return false
        val ballistic = BallisticShield.canAim(player)
        if (!ballistic && !DirectionalShield.canAim(player)) return false
        val stack = player.mainHandItem
        val gun = stack.item as? IGun ?: return false
        val operator = IClientPlayerGunOperator.fromLocalPlayer(player)
        val data = operator.dataHolder
        if (data.clientStateLock || data.isCharging) return false
        val machine = TimelessAPI.getGunDisplay(stack).orElse(null)?.animationStateMachine ?: return false
        if (!machine.isInitialized) return false

        val state = Inspection(player, player.inventory.selected, gun.getGunId(stack), player.offhandItem.item,
            machine, ballistic, player.level().gameTime, if (ballistic) action else null)
        inspection = state
        if (!ballistic) record(state)
        return ballistic
    }

    private fun record(state: Inspection) {
        state.before = state.currentTracks()
        state.hidesCrosshair = state.machine.context?.shouldHideCrossHair() == true
        state.recording = true
    }

    @JvmStatic
    fun started(player: LocalPlayer) {
        val state = current(player)?.takeIf { it.recording } ?: return
        state.recording = false
        val changed = state.currentTracks().filter { (track, runner) ->
            state.before[track] !== runner && !runner.isStopped
        }
        state.tracks = changed.filterValues { it.animation.name.contains("inspect", ignoreCase = true) }
            .ifEmpty { changed }
        state.hidesCrosshair = !state.hidesCrosshair && state.machine.context?.shouldHideCrossHair() == true
        state.before = emptyMap()
        if (!state.isPlaying()) release(state, player.level().gameTime)
    }

    fun tick(player: LocalPlayer?) {
        val state = current(player) ?: return
        val now = state.player.level().gameTime
        val action = state.pending
        if (action != null) {
            val mc = Minecraft.getInstance()
            if (mc.screen != null || !mc.options.cameraType.isFirstPerson || state.player.isInvisible || now < state.started) {
                inspection = null
            } else if (now >= state.started + PREPARE_TICKS) {
                state.pending = null
                record(state)
                action.inspect()
            }
            return
        }
        val released = state.released
        if (released != null) {
            if (now >= released + PREPARE_TICKS) inspection = null
        } else if (!state.isPlaying()) {
            release(state, now)
        }
    }

    private fun release(state: Inspection, now: Long) {
        if (state.ballistic) state.released = now else inspection = null
    }

    fun directional(player: LocalPlayer): Boolean = current(player)?.let { !it.ballistic } == true

    fun ballistic(player: LocalPlayer): Boolean = current(player)?.ballistic == true

    fun pose(player: LocalPlayer, partial: Float): BallisticPose? {
        val state = current(player)?.takeIf { it.ballistic } ?: return null
        val now = player.level().gameTime + partial.toDouble()
        val elapsed = state.released?.let { PREPARE_TICKS - (now - it) } ?: (now - state.started)
        return BallisticPose(ease(elapsed / STOW_TICKS), ease((elapsed - STOW_TICKS) / HAND_TICKS))
    }

    private fun ease(value: Double): Float {
        val t = value.coerceIn(0.0, 1.0).toFloat()
        return t * t * (3f - 2f * t)
    }
}
