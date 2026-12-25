package com.qlyst.shared

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.toLocalDateTime

/** Wann das Mithören von selbst endet. Beendet wird es sonst nur vom Nutzer. */
object ListeningRule {
    /** Letzter eigener Cue durch, Timecode steht, nichts mehr zu erledigen. */
    val afterLastCue: Duration = 5.minutes

    /** Timecode steht, es kommt aber noch etwas: Pause. */
    val pause: Duration = 45.minutes

    /** Seit dem Start noch kein Timecode. */
    val waiting: Duration = 2.hours

    /** Danach ist immer Schluss, auch wenn der Timecode weiterläuft. */
    val maximum: Duration = 4.hours

    fun endsAt(startedAt: Instant, lastTimecodeAt: Instant?, lastCueDone: Boolean, hasOpenTask: Boolean): Instant {
        val limit = startedAt + maximum
        if (lastTimecodeAt == null) return minOf(limit, startedAt + waiting)
        val rest = if (lastCueDone && !hasOpenTask) afterLastCue else pause
        return minOf(limit, lastTimecodeAt + rest)
    }
}

/**
 * Welche Aufgabenlisten sind gerade fällig? Gleiche Regeln wie in der Web-App
 * (renderLiveChecklists).
 */
object ChecklistSchedule {
    fun dueIds(show: Show, currentCue: Cue?, time: Instant, zone: TimeZone = TimeZoneContext.System.currentTimeZone()): Set<String> {
        val cues = show.cues.sortedBy { Timecode.seconds(it.tc) }
        val now = clock(time, zone)
        return show.checklists.orEmpty().filter { checklist ->
            when (checklist.trigger.type) {
                "before-first-cue" -> currentCue == null || currentCue.id == cues.firstOrNull()?.id
                "after-cue" -> {
                    val trigger = cues.firstOrNull { it.id == checklist.trigger.cueId }
                    currentCue != null && trigger != null &&
                        Timecode.seconds(currentCue.tc) >= Timecode.seconds(trigger.tc)
                }
                "time" -> now >= (checklist.trigger.time ?: "99:99")
                else -> false
            }
        }.map { it.id }.toSet()
    }
}

/** Uhrzeit als HH:mm. */
fun clock(time: Instant, zone: TimeZone = TimeZoneContext.System.currentTimeZone()): String {
    val local = time.toLocalDateTime(zone)
    return "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}
