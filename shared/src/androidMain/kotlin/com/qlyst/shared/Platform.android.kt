package com.qlyst.shared

import android.content.Context
import android.content.SharedPreferences
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import java.util.concurrent.TimeUnit

internal actual fun platformHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(WebSockets)
    // Bemerkt eine tote Verbindung, wenn der Server nicht auf den Ping antwortet
    engine { config { pingInterval(10, TimeUnit.SECONDS) } }
}

class AndroidStore(context: Context) : Store {
    private val prefs: SharedPreferences = context.getSharedPreferences("tccue", Context.MODE_PRIVATE)

    override fun string(key: String): String? = prefs.getString(key, null)
    override fun bool(key: String): Boolean? = if (key in prefs) prefs.getBoolean(key, false) else null
    override fun set(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    override fun set(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
}
