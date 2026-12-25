package com.tccue.app

import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class Listening(
    val isOn: Boolean = false,
    /** Wann es von selbst endet, wenn kein Timecode mehr kommt (HH:mm). */
    val endsAt: String? = null,
)

/**
 * Banner und Hintergrundbetrieb laufen genau dann, wenn der Nutzer mithört. Treibt beides
 * im Sekundentakt an, unabhängig von der Oberfläche.
 */
class ShowRuntime(
    val client: ShowClient,
    val platform: Platform,
    private val scope: CoroutineScope,
) {
    private val store = client.store
    private val feed = BannerFeed()
    private var loop: Job? = null

    private val _listening = MutableStateFlow(Listening())
    val listening: StateFlow<Listening> = _listening.asStateFlow()

    private val _isTimecodeRunning = MutableStateFlow(false)
    val isTimecodeRunning: StateFlow<Boolean> = _isTimecodeRunning.asStateFlow()

    private var startedAt = Instant.DISTANT_PAST
    private var lastTimecodeAt: Instant? = null

    /**
     * Letzter Cue war durch, als der Timecode zuletzt lief. Bleibt so, wenn danach jemand
     * an den Anfang zurückspult.
     */
    private var showFinished = false

    private var lastTick = Instant.DISTANT_PAST
    private var lastTc = ""
    private var movingTicks = 0
    private var backgroundSince: Instant? = null

    val server: String get() = store.string(Keys.SERVER)?.trim().orEmpty()

    fun start() {
        if (loop != null) return
        client.onCueFire = ::cueFired
        connect()
        lastTick = Clock.System.now()
        loop = scope.launch {
            while (true) {
                tick(Clock.System.now())
                delay(1.seconds)
            }
        }
    }

    fun connect() {
        if (server.isNotEmpty()) client.connect(server)
    }

    fun setInBackground(value: Boolean) {
        backgroundSince = if (value) Clock.System.now() else null
        client.isInBackground = value
        if (!value) {
            platform.clearNotifications()
            connect()
        }
        tick(Clock.System.now())
    }

    /** Nur bei geöffneter App aufrufen, sonst lässt Android den Hintergrundbetrieb nicht zu. */
    fun startListening(now: Instant = Clock.System.now()) {
        if (_listening.value.isOn) return
        startedAt = now
        lastTimecodeAt = null
        showFinished = false
        feed.reset()
        _listening.value = Listening(isOn = true)
        tick(now)
    }

    /** Einziger Weg zum Beenden: Knopf in der App, Banner, Abmelden oder abgelaufene Zeit. */
    fun stopListening() {
        if (!_listening.value.isOn) return
        _listening.value = Listening()
        platform.stopRunning()
        platform.hideBanner()
    }

    fun disconnect() {
        stopListening()
        client.disconnect()
    }

    internal fun tick(now: Instant) {
        // Lücke im Takt: Das System hatte die App angehalten, die Verbindung ist vermutlich tot.
        if (now - lastTick > 5.seconds) client.reconnectAfterBackground()
        measureTimecode(now)

        client.updateTriggeredChecklists(now)
        if (client.needsLogin) stopListening()
        if (_listening.value.isOn) keepListening(now) else pauseIfUnused(now)
    }

    private fun measureTimecode(now: Instant) {
        if (now - lastTick <= 500.milliseconds) return
        // Erst nach zwei Schritten vorwärts zählen: Beim Verbinden springt der Wert einmal,
        // und Zurückspulen nach der Show ist kein laufender Timecode.
        val tc = client.currentTc.value
        val moved = client.connection.value == ConnectionState.CONNECTED && tc > lastTc
        movingTicks = if (moved) movingTicks + 1 else 0
        lastTc = tc
        lastTick = now
        _isTimecodeRunning.value = movingTicks >= 2
    }

    private fun keepListening(now: Instant) {
        val lastCueDone = client.currentCue.value != null && client.nextCue.value == null
        if (_isTimecodeRunning.value) {
            lastTimecodeAt = now
            showFinished = lastCueDone
        } else if (lastCueDone) {
            showFinished = true
        }
        val end = ListeningRule.endsAt(startedAt, lastTimecodeAt, showFinished, client.openChecklist != null)
        if (end <= now) {
            stopListening()
            if (!showFinished) platform.notifyStopped()
            return
        }
        _listening.value = Listening(isOn = true, endsAt = clock(end))
        platform.keepRunning()
        refreshBanner(now)
    }

    private fun refreshBanner(now: Instant) {
        val (banner, changed) = feed.next(client, now)
        platform.showBanner(banner, changed)
    }

    /** Ohne Mithören braucht die App im Hintergrund keine Verbindung. Zurück geht es mit [connect]. */
    private fun pauseIfUnused(now: Instant) {
        val since = backgroundSince ?: return
        if (now - since > 30.seconds && client.connection.value != ConnectionState.DISCONNECTED) client.pause()
    }

    private fun cueFired(cue: Cue) {
        if (backgroundSince == null) {
            if (store.bool(Keys.HAPTICS) ?: true) platform.alarm()
        } else if (_listening.value.isOn) {
            if (store.bool(Keys.CUE_ALERT) ?: false) {
                platform.notifyCue(cue)
                platform.alarm()
            }
            // Nicht erst beim nächsten Takt
            refreshBanner(Clock.System.now())
        }
    }
}
