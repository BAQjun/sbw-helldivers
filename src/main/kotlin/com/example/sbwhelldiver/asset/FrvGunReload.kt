package com.example.sbwhelldiver.asset

import com.example.sbwhelldiver.MOD_ID
import com.google.gson.JsonParser
import kotlin.math.roundToLong

internal object FrvGunReload {
    val frames = checkNotNull(javaClass.getResourceAsStream(
        "/assets/$MOD_ID/helldivers/frv_gun_pose_timeline.json"))
        .bufferedReader(Charsets.UTF_8).use { reader ->
            JsonParser.parseReader(reader).asJsonArray.map { it.asJsonObject }
        }

    private fun tick(seconds: Double) = (seconds * 20.0).roundToLong()

    val durationTicks = tick(frames.last()["time"].asDouble)
    val soundsByTick = frames.mapNotNull { frame ->
        frame["sound"]?.let { tick(frame["time"].asDouble) to it.asString }
    }.groupBy({ it.first }, { it.second })
}
