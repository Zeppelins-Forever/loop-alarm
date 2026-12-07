package com.cornetum.loopalarm.core

import kotlin.math.roundToInt

/**
 * Volume rules. The phone's alarm volume has only a few integer steps (often 7 or 15,
 * depending on the phone) and its minimum is often 1, so percentages snap to steps.
 */
object Volume {

    /**
     * The alarm volume to enforce, in %, or null to leave the phone's volume alone.
     * A per-alarm override wins; otherwise the app-wide lock applies if it is on.
     */
    fun targetPercent(alarm: Alarm?, settings: Settings): Int? =
        alarm?.volumeOverride ?: if (settings.lockVolume) settings.lockPercent else null

    fun percentToIndex(percent: Int, minIndex: Int, maxIndex: Int): Int =
        (percent.coerceIn(0, 100) / 100.0 * maxIndex).roundToInt().coerceIn(minIndex, maxIndex)

    fun indexToPercent(index: Int, maxIndex: Int): Int =
        if (maxIndex <= 0) 0 else (index * 100.0 / maxIndex).roundToInt()

    fun describe(percent: Int, minIndex: Int, maxIndex: Int): String {
        val i = percentToIndex(percent, minIndex, maxIndex)
        return "Step $i of $maxIndex (${indexToPercent(i, maxIndex)}%)"
    }
}
