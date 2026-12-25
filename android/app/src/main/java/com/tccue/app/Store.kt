package com.tccue.app

import android.content.Context
import android.content.SharedPreferences

/** Kleine Einstellungen auf dem Gerät. */
interface Store {
    fun string(key: String): String?
    fun bool(key: String): Boolean?

    /** `null` entfernt den Eintrag. */
    fun set(key: String, value: String?)
    fun set(key: String, value: Boolean)
}

/** Schlüssel nicht umbenennen, sonst ist nach dem Update die Anmeldung weg. */
object Keys {
    const val SERVER = "serverURL"
    const val ACCESS = "access"
    const val GATED = "serverGated"
    const val GEWERK = "viewerGewerk"
    const val POSITION = "viewerPosition"
    const val HAPTICS = "hapticsEnabled"
    const val FLASH = "screenFlashEnabled"
    const val CUE_ALERT = "cueAlertEnabled"
    const val MASTER_DATA = "masterData"
}

class AndroidStore(context: Context) : Store {
    private val prefs: SharedPreferences = context.getSharedPreferences("tccue", Context.MODE_PRIVATE)

    override fun string(key: String): String? = prefs.getString(key, null)
    override fun bool(key: String): Boolean? = if (key in prefs) prefs.getBoolean(key, false) else null
    override fun set(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    override fun set(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
}
