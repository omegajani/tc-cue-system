package com.tccue.app

import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.Instant

/** Inhalt des Banners. */
data class Banner(
    val cue: Cue?,
    val next: Cue?,
    val tc: String,
    /** Zeitpunkt, an dem der Timecode auf null stand. Nur bei laufendem Timecode. */
    val tcAnchor: Instant?,
    val show: Show?,
    /** Fällige Aufgabenliste mit offenen Punkten. */
    val task: Checklist?,
    val at: Instant,
) {
    val isTcRunning: Boolean get() = tcAnchor != null
}

/** Entscheidet, wann das Banner erneuert wird. Die Systeme erlauben nur wenige Updates. */
class BannerFeed {
    private var previousSample: Pair<Double, Instant>? = null
    private var anchor: Instant? = null
    private var anchorSetAt = Instant.DISTANT_PAST
    private var published: Banner? = null

    fun reset() {
        previousSample = null
        anchor = null
        published = null
    }

    /** Aktueller Inhalt und ob er sich gegenüber dem gezeigten geändert hat. */
    fun next(client: ShowClient, now: Instant): Pair<Banner, Boolean> {
        val tc = client.currentTc.value
        val anchorChanged = updateAnchor(Timecode.secondsOrNull(tc), now)
        val banner = Banner(
            cue = client.currentCue.value, next = client.nextCue.value, tc = tc, tcAnchor = anchor,
            show = client.activeShow.value, task = client.openChecklist, at = now,
        )
        val changed = anchorChanged || isNew(banner)
        if (changed) published = banner
        return banner to changed
    }

    private fun isNew(banner: Banner): Boolean {
        val old = published ?: return true
        return banner.cue != old.cue || banner.next != old.next || banner.show != old.show ||
            banner.task != old.task || banner.at - old.at > REFRESH ||
            (!banner.isTcRunning && banner.tc != old.tc)
    }

    private fun isRunning(seconds: Double?, now: Instant): Boolean {
        val previous = previousSample
        // Cue zwischen zwei Takten: zu kurz, um eine Bewegung zu erkennen
        if (seconds != null && previous != null && now - previous.second < 500.milliseconds) return anchor != null
        previousSample = seconds?.let { it to now }
        if (seconds == null || previous == null) return false
        val elapsed = (now - previous.second).toDouble(DurationUnit.SECONDS)
        val advanced = seconds - previous.first
        return elapsed < 3 && advanced > 0.1 && advanced < elapsed + 2
    }

    private fun updateAnchor(seconds: Double?, now: Instant): Boolean {
        val old = anchor
        if (!isRunning(seconds, now) || seconds == null) {
            anchor = null
            return old != null
        }
        val drift = old?.let { abs((now - it).toDouble(DurationUnit.SECONDS) - seconds) }
        if (drift != null && drift <= 1.25 && now - anchorSetAt <= REFRESH) return false
        anchor = now - seconds.seconds
        anchorSetAt = now
        return true
    }

    private companion object {
        /** Spätestens dann erneuern, damit das Banner nicht als veraltet gilt. */
        val REFRESH = 30.seconds
    }
}
