package com.stormvr.app.vrroom

import kotlin.math.abs

internal fun wrapDegrees(angle: Float): Float {
    val turn = angle % 360f
    return when {
        turn >= 180f -> turn - 360f
        turn < -180f -> turn + 360f
        else -> turn
    }
}

/** Mantém o ganho perto do centro e mapeia o restante do arco até o limite sem inverter o sentido. */
internal fun applySaberGain(angle: Float, gain: Float, limit: Float): Float {
    val magnitude = abs(angle)
    val amplified = magnitude * gain
    val frontLimit = 1.45f
    if (amplified <= frontLimit) return angle * gain
    val frontInput = frontLimit / gain
    val fraction = ((magnitude - frontInput) / (limit - frontInput)).coerceAtMost(1f)
    val mapped = frontLimit + fraction * (limit - frontLimit)
    return if (angle < 0f) -mapped else mapped
}
