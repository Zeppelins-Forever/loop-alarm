package com.cornetum.loopalarm.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Scheduling math. All functions are pure: they take the state and "now" and return answers
 * or a new state. The Android side (system/Scheduler.kt) only turns the answers into
 * AlarmManager calls and notifications.
 */
object Schedule {

    /** An alarm that fires more than this late (phone off, etc.) is reported as missed instead of ringing. */
    const val LATE_WINDOW_MS = 10 * 60_000L

    /** AlarmManager may deliver a hair before or after the target; treat this much as "now". */
    const val DUE_TOLERANCE_MS = 1_500L

    /** First occurrence of [alarm]'s time strictly after [after], in [zone]. Handles DST: a time
     *  that doesn't exist that day (spring forward) moves to the first valid moment after it. */
    fun nextOccurrence(alarm: Alarm, after: Long, zone: ZoneId): Long {
        val start = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        val time = LocalTime.of(alarm.hour, alarm.minute)
        for (d in 0L..8L) {
            val date = start.plusDays(d)
            if (alarm.repeats && date.dayOfWeek.value !in alarm.days) continue
            val at = ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli()
            if (at > after) return at
        }
        error("no occurrence found for alarm ${alarm.id}") // unreachable: a week always contains a match
    }

    enum class Kind { ALARM, SNOOZE }

    /** One pending ring. [alarmId] is null only for the test alarm. */
    data class Event(val kind: Kind, val at: Long, val alarmId: String?, val snoozeId: String? = null)

    /** Every pending ring, soonest first. Overdue rings (at < now) are included on purpose. */
    fun events(state: AppState, zone: ZoneId): List<Event> {
        val list = ArrayList<Event>()
        for (a in state.alarms) {
            if (!a.enabled) continue
            list += Event(Kind.ALARM, nextOccurrence(a, a.anchor, zone), a.id)
        }
        for (s in state.snoozes) list += Event(Kind.SNOOZE, s.at, s.alarmId, s.id)
        list.sortBy { it.at }
        return list
    }

    /** Rings that should start now (on time or up to [LATE_WINDOW_MS] late). */
    fun due(state: AppState, now: Long, zone: ZoneId): List<Event> =
        events(state, zone).filter { it.at <= now + DUE_TOLERANCE_MS && it.at >= now - LATE_WINDOW_MS }

    /** Rings that were missed by more than [LATE_WINDOW_MS]. */
    fun stale(state: AppState, now: Long, zone: ZoneId): List<Event> =
        events(state, zone).filter { it.at < now - LATE_WINDOW_MS }

    /** Rings in the next [hours] hours, for the upcoming-alarm notifications. */
    fun upcoming(state: AppState, now: Long, zone: ZoneId, hours: Int): List<Event> {
        if (hours <= 0) return emptyList()
        val end = now + hours * 3_600_000L
        return events(state, zone).filter { it.at > now + DUE_TOLERANCE_MS && it.at <= end }
    }

    /** Marks events as finished: repeating alarms move to their next occurrence, one-time alarms
     *  switch off, snoozes are removed. */
    fun markDone(state: AppState, done: List<Event>): AppState {
        if (done.isEmpty()) return state
        val snoozeIds = done.mapNotNull { it.snoozeId }.toSet()
        val alarmEvents = done.filter { it.kind == Kind.ALARM }.associateBy { it.alarmId }
        return state.copy(
            snoozes = state.snoozes.filter { it.id !in snoozeIds },
            alarms = state.alarms.map { a ->
                val e = alarmEvents[a.id] ?: return@map a
                if (a.repeats) a.copy(anchor = maxOf(a.anchor, e.at))
                else a.copy(anchor = maxOf(a.anchor, e.at), enabled = false)
            },
        )
    }

    /** Skips one upcoming ring. Returns the new state. */
    fun skip(state: AppState, event: Event): AppState = markDone(state, listOf(event))

    /** Reverses [skip] if the ring is still in the future. */
    fun undoSkip(state: AppState, event: Event, previous: Alarm?, previousSnooze: Snooze?, now: Long): AppState {
        if (event.at <= now) return state
        return when (event.kind) {
            Kind.ALARM -> if (previous == null) state else state.copy(
                alarms = state.alarms.map { if (it.id == previous.id) it.copy(anchor = previous.anchor, enabled = previous.enabled) else it },
            )
            Kind.SNOOZE -> if (previousSnooze == null || state.snoozes.any { it.id == previousSnooze.id }) state
            else state.copy(snoozes = state.snoozes + previousSnooze)
        }
    }

    /** What's needed to undo skipping several rings at once. */
    @kotlinx.serialization.Serializable
    data class SkipUndo(val alarms: List<Alarm> = emptyList(), val snoozes: List<Snooze> = emptyList())

    /** Skips every ring in the next [hours] hours ("I'm awake"). Returns the new state and undo data. */
    fun skipWindow(state: AppState, now: Long, zone: ZoneId, hours: Int): Pair<AppState, SkipUndo> {
        val events = upcoming(state, now, zone, hours)
        val ids = events.mapNotNull { if (it.kind == Kind.ALARM) it.alarmId else null }.toSet()
        val snoozeIds = events.mapNotNull { it.snoozeId }.toSet()
        val undo = SkipUndo(state.alarms.filter { it.id in ids }, state.snoozes.filter { it.id in snoozeIds })
        return markDone(state, events) to undo
    }

    /** Reverses [skipWindow]: puts back alarms' previous anchors and the cancelled snoozes. */
    fun undoSkipWindow(state: AppState, undo: SkipUndo): AppState {
        val prev = undo.alarms.associateBy { it.id }
        return state.copy(
            alarms = state.alarms.map { a -> prev[a.id]?.let { p -> a.copy(anchor = p.anchor, enabled = p.enabled) } ?: a },
            snoozes = state.snoozes + undo.snoozes.filter { s -> state.snoozes.none { it.id == s.id } },
        )
    }

    /** Use whenever an alarm is created, enabled or re-timed, so it rings at its next time from now. */
    fun touch(alarm: Alarm, now: Long): Alarm = alarm.copy(anchor = now)

    // ---- display helpers (English only) ----

    private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun daysSummary(days: Set<Int>): String = when {
        days.isEmpty() -> "Once"
        days.size == 7 -> "Every day"
        days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
        days == setOf(6, 7) -> "Weekends"
        else -> days.sorted().joinToString(", ") { DAY_NAMES[it - 1] }
    }

    fun dayName(isoDay: Int) = DAY_NAMES[isoDay - 1]

    /** "in 7 h 15 min", "in 3 min", "in less than a minute". */
    fun untilText(at: Long, now: Long): String {
        val mins = (at - now + 59_999) / 60_000
        if (mins <= 0) return "now"
        val d = mins / 1440
        val h = (mins % 1440) / 60
        val m = mins % 60
        return buildString {
            append("in ")
            if (d > 0) append("$d d ")
            if (h > 0) append("$h h ")
            if (m > 0 || (d == 0L && h == 0L)) append("$m min")
        }.trim()
    }
}
