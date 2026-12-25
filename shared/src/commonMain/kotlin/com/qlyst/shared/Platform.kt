package com.qlyst.shared

import kotlinx.coroutines.flow.StateFlow

/** Was jedes System selbst erledigen muss. Alles andere ist gemeinsamer Code. */
interface Platform {
    /** Vorgabe, solange der Nutzer keinen Server eingetragen hat. */
    val defaultServer: String

    /** Beim Mithören jede Sekunde aufgerufen. Hält die App auch bei gesperrtem Handy am Laufen. */
    fun keepRunning()
    fun stopRunning()

    /**
     * Beim Mithören jede Sekunde aufgerufen. [changed] ist nur `true`, wenn es etwas Neues zu
     * zeigen gibt; das Banner zählt den Timecode dazwischen selbst weiter.
     */
    fun showBanner(banner: Banner, changed: Boolean)
    fun hideBanner()

    /** Kräftige Vibration, auch bei gesperrtem Handy. */
    fun alarm()
    fun notifyCue(cue: Cue)

    /** Mithören ist von selbst zu Ende gegangen, obwohl noch Cues kommen. */
    fun notifyStopped()
    fun clearNotifications()

    /** Fragt nach der Freigabe für Mitteilungen. `false`, wenn sie fehlt. */
    suspend fun requestNotifications(): Boolean

    /** Was dem Mithören gerade im Weg steht. */
    val problem: StateFlow<PlatformProblem?>

    val servers: StateFlow<List<DiscoveredServer>>
    fun startDiscovery()
    fun stopDiscovery()

    val texts: PlatformTexts
}

data class PlatformProblem(
    val text: String,
    /** Banner oder Hintergrundbetrieb gehen nicht. Sonst nur ein Hinweis. */
    val isError: Boolean,
    val action: String? = null,
    val resolve: () -> Unit = {},
)

data class PlatformTexts(val listeningHelp: String, val notificationsDenied: String)
