package com.example.sbwhelldiver.entity

// Server state. The controller owns only the current press. Every missile keeps
// its own aim vector, so dropping this reference permanently commits the hit point.
internal class StormArmament<T>(private val onRelease: (T) -> Unit) {
    companion object {
        const val BELT_SIZE = 300
        const val SPARE_BELTS = 6
        const val RELOAD = 80
        const val WIND = 10
        const val CAPACITY = 20
    }

    var rounds = BELT_SIZE
        private set
    var belts = SPARE_BELTS
        private set
    var missiles = CAPACITY
        private set
    var smoke = CAPACITY
        private set
    var reload = 0
        private set
    var spin = 0
        private set
    var phase = 0
        private set
    var missileDelay = 0
        private set
    var smokeDelay = 0
        private set
    private var held = false
    var active: T? = null
        private set

    fun restore(ammo: Int, reserve: Int, rockets: Int, charges: Int, remaining: Int, launchWait: Int, smokeWait: Int) {
        rounds = ammo.coerceIn(0, BELT_SIZE)
        belts = reserve.coerceIn(0, SPARE_BELTS)
        missiles = rockets.coerceIn(0, CAPACITY)
        smoke = charges.coerceIn(0, CAPACITY)
        reload = if (belts > 0 && rounds == 0) remaining.coerceIn(0, RELOAD) else 0
        missileDelay = launchWait.coerceIn(0, 5)
        smokeDelay = smokeWait.coerceIn(0, 100)
        spin = 0
        phase = 0
        release()
    }

    fun release() {
        held = false
        active?.let(onRelease)
        active = null
    }

    fun trigger(down: Boolean, launch: (Int) -> T?) {
        if (!down) return release()
        if (held) return
        held = true
        if (missiles == 0 || missileDelay > 0) return
        active = launch(CAPACITY - missiles) ?: return
        missiles--
        missileDelay = 5
    }

    fun dispenseSmoke(): Boolean {
        if (smoke == 0 || smokeDelay != 0) return false
        smoke--
        smokeDelay = 100
        return true
    }

    fun reloadBelt(): Boolean {
        if (reload != 0 || belts == 0 || rounds == BELT_SIZE) return false
        rounds = 0
        reload = RELOAD
        return true
    }

    fun tick(fire: Boolean, shoot: (Int) -> Boolean) {
        if (missileDelay > 0) missileDelay--
        if (smokeDelay > 0) smokeDelay--
        if (reload > 0 && --reload == 0) {
            belts--
            rounds = BELT_SIZE
        }
        spin = (spin + if (fire && rounds > 0) 1 else -1).coerceIn(0, WIND)
        // At 600 rounds/min per bank, each 3-tube rotor advances 60 degrees per tick.
        phase = (phase + 60 * spin / WIND) % 360
        if (fire && rounds > 0) {
            // Three tubes are 120 degrees apart. Align the next bank during spin-up
            // even after an interrupted burst. The right bank trails by 60 degrees.
            val firingPhase = if (rounds % 2 == 0) 90 else 150
            val remaining = WIND - spin
            val advance = 30 * remaining * (WIND + spin + 1) / WIND
            val correction = Math.floorMod(firingPhase - phase - advance + 60, 120) - 60
            phase = (phase + 360 + correction / (remaining + 1)) % 360
            if (spin == WIND && shoot(BELT_SIZE - rounds)) rounds--
        }
    }
}
