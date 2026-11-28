package com.example.sbwhelldiver.survival

/** Debounces the loop against short power interruptions and sustained low throughput. */
internal class MachineWorkAudio {
    private var poweredTicks = 0
    private var playing = false

    fun tick(working: Boolean): Boolean {
        poweredTicks = when {
            working -> minOf(poweredTicks + 1, START_TICKS)
            playing -> maxOf(poweredTicks - MISSED_TICK_COST, 0)
            else -> 0
        }

        // After startup, brief stalls drain the reserve. Repeated stalls still silence the loop.
        playing = if (playing) poweredTicks > 0 else poweredTicks == START_TICKS
        return playing
    }

    private companion object {
        const val START_TICKS = 20
        const val MISSED_TICK_COST = 4
    }
}
