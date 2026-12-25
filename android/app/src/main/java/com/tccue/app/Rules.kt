package com.tccue.app

import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.toLocalDateTime

/** Wann das Mithören von selbst endet. Beendet wird es sonst nur vom Nutzer. */
object ListeningRule {
    fun endsAt(startedAt: Instant, lastTimecodeAt: Instant?, lastCueDone: Boolean, hasOpenTask: Boolean): Instant {
        val times = MasterData.current.listening
        val limit = startedAt + times.maximum.seconds
        if (lastTimecodeAt == null) return minOf(limit, startedAt + times.waiting.seconds)
        val rest = if (lastCueDone && !hasOpenTask) times.afterLastCue else times.pause
        return minOf(limit, lastTimecodeAt + rest.seconds)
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
