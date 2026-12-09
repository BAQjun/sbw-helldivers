package com.example.sbwhelldiver.compat

import com.atsuishio.superbwarfare.data.gun.AmmoConsumer
import com.atsuishio.superbwarfare.data.gun.GunData

internal object SuperbWarfareApi {
    private val ammoInitializer = AmmoConsumer::class.java.methods.firstOrNull {
        it.name == "init" && it.parameterCount == 0
    }
    private val ammoInitialized = ammoInitializer?.let { AmmoConsumer::class.java.getMethod("initialized") }
    private val nbtVersion = GunData::class.java.fields.firstOrNull { it.name == "nbtVersion" }
    private val invalidateState = nbtVersion?.type?.getMethod("invalidateState")

    fun prepareAmmoConsumer(consumer: AmmoConsumer) {
        if (ammoInitialized?.invoke(consumer) == false) ammoInitializer?.invoke(consumer)
    }

    fun invalidateGunState(data: GunData) {
        // 0.8.9 caches virtual stacks using an NBT version. 0.8.10 saves state from the live data.
        invalidateState?.invoke(nbtVersion?.get(data))
    }
}
