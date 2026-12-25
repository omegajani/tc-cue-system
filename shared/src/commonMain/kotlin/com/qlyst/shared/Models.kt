package com.qlyst.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Wie der Server: Unbekanntes überlesen, fehlende Angaben beim Speichern weglassen. */
internal val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class Cue(
    val id: String,
    val tc: String,
    val title: String = "",
    val message: String = "",
    /** hex "#rrggbb" */
    val color: String = "",
    /** null = für alle */
    val gewerk: String? = null,
    /** leer = ganzes Gewerk */
    val positions: List<String>? = null,
)

@Serializable
data class ShowPosition(val id: String, val name: String, val startTc: String, val endTc: String)

@Serializable
data class ChecklistTrigger(val type: String, val cueId: String? = null, val time: String? = null)

@Serializable
data class ChecklistItem(val id: String, val text: String, val checked: Boolean = false)

@Serializable
data class Checklist(
    val id: String,
    val title: String,
    val trigger: ChecklistTrigger,
    val items: List<ChecklistItem> = emptyList(),
    val gewerk: String? = null,
    val positions: List<String>? = null,
) {
    val isComplete: Boolean get() = items.isNotEmpty() && items.all { it.checked }
}

@Serializable
data class Show(
    val id: String,
    val name: String,
    val cues: List<Cue> = emptyList(),
    val positions: List<ShowPosition> = emptyList(),
    val checklists: List<Checklist>? = null,
)

/** Ausschnitt aus GET /api/config */
@Serializable
internal data class ServerConfig(
    val gewerkPositions: Map<String, List<String>>? = null,
    val access: AccessState? = null,
) {
    @Serializable
    data class AccessState(val gated: Boolean? = null)
}

@Serializable
internal data class TcUpdate(
    val tc: String,
    val currentCue: Cue? = null,
    val nextCue: Cue? = null,
    val currentPosition: ShowPosition? = null,
)

@Serializable
internal data class CueFire(val tc: String, val cue: Cue, val nextCue: Cue? = null)

@Serializable
internal data class Health(val ok: Boolean, val tc: String = "")

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED }

data class DiscoveredServer(val name: String, val url: String)

object Timecode {
    const val NONE = "--:--:--:--"

    fun secondsOrNull(tc: String): Double? {
        val parts = tc.split(":").mapNotNull { it.toDoubleOrNull() }
        if (parts.size != 4) return null
        return parts[0] * 3600 + parts[1] * 60 + parts[2] + parts[3] / 25
    }

    fun seconds(tc: String): Double = secondsOrNull(tc) ?: 0.0

    fun duration(seconds: Int): String {
        if (seconds < 60) return "${seconds}s"
        val rest = seconds % 60
        return if (rest == 0) "${seconds / 60}m" else "${seconds / 60}m ${rest}s"
    }
}
