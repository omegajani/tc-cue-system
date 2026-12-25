package com.tccue.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Kommt vom Server (server/src/masterData.ts). Die Positionen gelten, solange dort keine
 * eigene Liste gepflegt ist.
 */
@Serializable
data class Gewerk(val id: String, val label: String, val positions: List<String>) {
    companion object {
        /** Zuletzt vom Server gemeldet. */
        val all: List<Gewerk> get() = MasterData.current.gewerke

        /** Nur bis zur ersten Verbindung und für ältere Server. Änderungen gehören in den Server. */
        val builtIn = listOf(
            Gewerk("licht", "Licht", listOf("Stellwerk", "Verfolger 1", "Verfolger 2")),
            Gewerk("ton", "Ton", listOf("Monitor", "FOH", "Radioraum")),
            Gewerk("buehne", "Bühne", listOf("Bühnenmeister", "Seite Links", "Seite Rechts", "Schnürboden")),
            Gewerk("regie", "Regie", listOf("Inspizient", "Regie-Pult")),
            Gewerk("video", "Video", listOf("Projektion")),
        )

        fun label(id: String): String = all.firstOrNull { it.id == id }?.label ?: id
    }
}

/**
 * Anmeldung per Passwort. Geprüft wird es vom Server (POST /api/config/login), hier
 * steht nur das Ergebnis, nie das Passwort.
 */
@Serializable
data class Access(val level: Level, val gewerk: String? = null) {
    @Serializable
    enum class Level {
        @SerialName("admin") ADMIN,
        @SerialName("meister") MEISTER,
        @SerialName("position") POSITION,
    }

    val label: String
        get() {
            val name = Gewerk.label(gewerk ?: "")
            return when (level) {
                Level.ADMIN -> "Admin"
                Level.MEISTER -> "$name · Meister"
                Level.POSITION -> name
            }
        }

    /**
     * Schränkt die Auswahl auf das ein, was das Passwort freigibt: Admin alles, Meister
     * das eigene Gewerk, Position nur eine einzelne Position darin.
     */
    fun limit(choice: Viewer): Viewer {
        if (level == Level.ADMIN || gewerk == null) return choice
        val position = if (choice.gewerk == gewerk) choice.position else ""
        return Viewer(gewerk, position, blocked = level == Level.POSITION && position.isEmpty())
    }

    companion object {
        fun stored(store: Store): Access? =
            store.string(Keys.ACCESS)?.let { runCatching { json.decodeFromString<Access>(it) }.getOrNull() }

        fun store(access: Access?, store: Store) =
            store.set(Keys.ACCESS, access?.let { json.encodeToString(it) })
    }
}

/** Wessen Cues und Aufgaben dieses Gerät zeigt. Ohne Gewerk alles. */
data class Viewer(
    val gewerk: String = "",
    /** Leer = alle Positionen des Gewerks (wie „Meister" in der Web-App). */
    val position: String = "",
    /** Anmeldung fehlt noch: nichts zeigen. */
    val blocked: Boolean = false,
) {
    val showsEverything: Boolean get() = gewerk.isEmpty() && !blocked

    val label: String?
        get() {
            if (gewerk.isEmpty()) return null
            val name = Gewerk.label(gewerk)
            return if (position.isEmpty()) name else "$name · $position"
        }

    fun store(store: Store) {
        store.set(Keys.GEWERK, gewerk)
        store.set(Keys.POSITION, position)
    }

    /** Gleiche Regeln wie `cueVisibleToIdentity` in der Web-App. */
    fun sees(gewerk: String?, positions: List<String>?): Boolean {
        if (blocked) return false
        if (showsEverything) return true
        if (gewerk.isNullOrEmpty()) return true // allgemein: für alle
        if (gewerk != this.gewerk) return false
        if (position.isEmpty() || positions.isNullOrEmpty()) return true
        return position in positions
    }

    fun filter(show: Show): Show = show.copy(
        cues = show.cues.filter { sees(it.gewerk, it.positions) },
        checklists = show.checklists?.filter { sees(it.gewerk, it.positions) },
    )

    companion object {
        fun stored(store: Store) =
            Viewer(store.string(Keys.GEWERK) ?: "", store.string(Keys.POSITION) ?: "")

        /**
         * Aktueller und nächster Cue innerhalb der sichtbaren Cues. Der Server meldet den
         * aktuellen Cue über alle Gewerke hinweg, der hier vielleicht gar nicht zu sehen ist.
         * TCs sind zweistellig aufgefüllt, der Textvergleich gilt für jede Framerate.
         */
        fun around(tc: String, cues: List<Cue>): Pair<Cue?, Cue?> {
            val sorted = cues.sortedBy { it.tc }
            if (tc.firstOrNull()?.isDigit() != true) return null to sorted.firstOrNull()
            return sorted.lastOrNull { it.tc <= tc } to sorted.firstOrNull { it.tc > tc }
        }
    }
}
