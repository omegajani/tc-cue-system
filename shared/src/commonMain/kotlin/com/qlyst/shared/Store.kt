package com.qlyst.shared

/** Kleine Einstellungen auf dem Gerät (UserDefaults bzw. SharedPreferences). */
interface Store {
    fun string(key: String): String?
    fun bool(key: String): Boolean?

    /** `null` entfernt den Eintrag. */
    fun set(key: String, value: String?)
    fun set(key: String, value: Boolean)
}

/** Dieselben Schlüssel wie in der bisherigen iOS-App: Nach dem Update bleibt man angemeldet. */
object Keys {
    const val SERVER = "serverURL"
    const val ACCESS = "access"
    const val GATED = "serverGated"
    const val GEWERK = "viewerGewerk"
    const val POSITION = "viewerPosition"
    const val HAPTICS = "hapticsEnabled"
    const val FLASH = "screenFlashEnabled"
    const val CUE_ALERT = "cueAlertEnabled"
}

class MemoryStore : Store {
    val values = mutableMapOf<String, Any>()
    override fun string(key: String) = values[key] as? String
    override fun bool(key: String) = values[key] as? Boolean
    override fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
    override fun set(key: String, value: Boolean) { values[key] = value }
}
