package com.cornetum.loopalarm.core

/** The bulk alarm creator: turns a time range and step into a list of independent alarms. */
object Bulk {

    const val MAX_ALARMS = 300

    /**
     * Minutes-of-day from [startMin] to [endMin] inclusive, every [stepMin] minutes.
     * If end is earlier than start the range crosses midnight (e.g. 23:30 to 00:30).
     * Throws IllegalArgumentException for a bad step or more than [MAX_ALARMS] results.
     */
    fun times(startMin: Int, endMin: Int, stepMin: Int): List<Int> {
        require(startMin in 0 until 1440 && endMin in 0 until 1440) { "Times must be within a day" }
        require(stepMin >= 1) { "Increment must be at least 1 minute" }
        val span = (endMin - startMin + 1440) % 1440
        val count = span / stepMin + 1
        require(count <= MAX_ALARMS) { "That would create $count alarms; the limit is $MAX_ALARMS" }
        return List(count) { (startMin + it * stepMin) % 1440 }
    }

    /** Builds the alarms. Each one is fully independent once created. */
    fun create(
        startMin: Int, endMin: Int, stepMin: Int,
        days: Set<Int>, label: String, sound: SoundChoice, volumeOverride: Int?, now: Long,
    ): List<Alarm> = times(startMin, endMin, stepMin).map { t ->
        Alarm(
            id = newId(), hour = t / 60, minute = t % 60, days = days, label = label,
            sound = sound, volumeOverride = volumeOverride, anchor = now, createdAt = now,
        )
    }
}
