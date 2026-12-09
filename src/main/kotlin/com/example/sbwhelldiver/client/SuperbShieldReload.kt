package com.example.sbwhelldiver.client

import com.atsuishio.superbwarfare.data.gun.GunData
import com.atsuishio.superbwarfare.data.gun.GunProp
import com.atsuishio.superbwarfare.item.gun.GunGeoItem
import com.atsuishio.superbwarfare.resource.gun.GunResource
import com.eliotlash.mclib.math.IValue
import com.example.sbwhelldiver.client.DirectionalShieldArmBlend.ReloadPhase
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import software.bernie.geckolib.animatable.GeoItem
import software.bernie.geckolib.core.animation.Animation
import software.bernie.geckolib.core.animation.ContextAwareAnimatableManager
import software.bernie.geckolib.core.keyframe.Keyframe
import java.util.WeakHashMap
import kotlin.math.abs

internal object SuperbShieldReload {
    private val releaseTicks = WeakHashMap<Animation, Double>()

    fun phase(stack: ItemStack, partial: Float): ReloadPhase {
        val data = GunData.from(stack)
        if (!data.reloading()) return ReloadPhase.IDLE
        val reload = data.reload
        val remaining = reload.time()
        if (remaining <= 0) {
            return if (reload.stage() == 3 && reload.finishTimer.get() in 1..4) ReloadPhase.RETURN
            else ReloadPhase.HANDLING
        }

        val empty = reload.empty()
        val total = data.get(if (empty) GunProp.EMPTY_RELOAD_TIME else GunProp.NORMAL_RELOAD_TIME)
        val elapsed = (total - remaining + partial).coerceAtLeast(0f)
        val cutoff = animationCutoff(stack, empty)?.takeIf { it < total }
            ?: (total - minOf(4f, total * .25f)).toDouble()
        return if (elapsed >= cutoff) ReloadPhase.RETURN else ReloadPhase.HANDLING
    }

    private fun animationCutoff(stack: ItemStack, empty: Boolean): Double? {
        val gun = stack.item as? GunGeoItem ?: return null
        val animations = GunResource.compute(stack)?.animation ?: return null
        val reload = animations.reload ?: (if (empty) animations.reloadEmpty else animations.reloadNormal) ?: return null
        val manager = gun.animatableInstanceCache.getManagerForId<GunGeoItem>(GeoItem.getId(stack))
        // The hotbar and held gun have separate controllers. SBW plays reloads on this context.
        @Suppress("UNCHECKED_CAST")
        val contexts = manager as? ContextAwareAnimatableManager<GunGeoItem, ItemDisplayContext>
        val firstPerson = contexts?.getManagerForContext(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND) ?: manager
        val controller = firstPerson.animationControllers.values.firstOrNull {
            it.currentAnimation?.animation()?.name() == reload
        } ?: return null
        val clip = controller.currentAnimation?.animation() ?: return null
        val release = releaseTicks.getOrPut(clip) { finalReturn(clip) ?: Double.NaN }
        val speed = controller.animationSpeed
        return if (release.isFinite() && speed > 0.0) release / speed else null
    }

    private fun finalReturn(clip: Animation): Double? {
        val hand = clip.boneAnimations().firstOrNull { it.boneName().equals("Lefthand", ignoreCase = true) }
            ?: return null
        val move = hand.positionKeyFrames()
        val rotate = hand.rotationKeyFrames()
        // Keep earlier trips to the grip during the reload. Only replace the final return segment.
        return listOf(move.xKeyframes(), move.yKeyframes(), move.zKeyframes(),
            rotate.xKeyframes(), rotate.yKeyframes(), rotate.zKeyframes())
            .mapNotNull(::returnStart).maxOrNull()?.takeIf { it >= clip.length() * .4 }
    }

    private fun returnStart(keys: List<Keyframe<IValue>>): Double? {
        val first = keys.firstOrNull()?.startValue()?.get() ?: return null
        if (abs(keys.last().endValue().get() - first) > .001) return null
        var time = 0.0
        var lastMove: Double? = null
        for (key in keys) {
            if (abs(key.startValue().get() - key.endValue().get()) > .001) lastMove = time
            time += key.length()
        }
        return lastMove
    }
}
