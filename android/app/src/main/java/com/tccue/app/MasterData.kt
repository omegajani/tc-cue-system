package com.tccue.app

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * Stammdaten vom Server (GET /api/config). Die letzten Werte bleiben gespeichert, damit sie
 * auch ohne Verbindung gelten.
 */
@Serializable
data class MasterData(
    val gewerke: List<Gewerk> = Gewerk.builtIn,
    val listening: ListeningTimes = ListeningTimes(),
) {
    /** Übernimmt, was brauchbar ist; ältere Server melden nichts davon. */
    internal fun updatedFrom(config: String): MasterData {
        val fields = runCatching { json.parseToJsonElement(config).jsonObject }.getOrNull() ?: return this
        return MasterData(
            fields.read<List<Gewerk>>("gewerke")?.takeIf { it.isNotEmpty() } ?: gewerke,
            fields.read<ListeningTimes>("listening")?.takeIf { it.isValid } ?: listening,
        )
    }

    companion object {
        @Volatile
        var current = MasterData()
            private set

        internal fun use(data: MasterData) { current = data }

        internal fun stored(store: Store): MasterData? =
            store.string(Keys.MASTER_DATA)?.let { runCatching { json.decodeFromString<MasterData>(it) }.getOrNull() }
    }
}

private inline fun <reified T> JsonObject.read(key: String): T? =
    get(key)?.let { runCatching { json.decodeFromJsonElement<T>(it) }.getOrNull() }

/**
 * Zeiten in Sekunden. Vorgaben nur bis zur ersten Verbindung und für ältere Server,
 * Änderungen gehören in den Server (server/src/masterData.ts).
 */
@Serializable
data class ListeningTimes(
    /** Letzter eigener Cue durch, Timecode steht, nichts mehr zu erledigen. */
    val afterLastCue: Double = 5.0 * 60,
    /** Timecode steht, es kommt aber noch etwas: Pause. */
    val pause: Double = 45.0 * 60,
    /** Seit dem Start noch kein Timecode. */
    val waiting: Double = 2.0 * 3600,
    /** Danach ist immer Schluss, auch wenn der Timecode weiterläuft. */
    val maximum: Double = 4.0 * 3600,
) {
    val isValid: Boolean get() = listOf(afterLastCue, pause, waiting, maximum).all { it > 0 }
}

/** „5 Minuten", „4 Stunden" */
fun durationLabel(seconds: Double): String {
    val duration: Duration = seconds.seconds
    val minutes = duration.inWholeMinutes + if (duration.inWholeSeconds % 60 > 0) 1 else 0
    return when {
        minutes >= 120 && minutes % 60 == 0L -> "${minutes / 60} Stunden"
        minutes == 1L -> "1 Minute"
        else -> "$minutes Minuten"
    }
}
