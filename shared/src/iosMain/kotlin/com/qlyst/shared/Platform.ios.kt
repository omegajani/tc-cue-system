package com.qlyst.shared

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.cinterop.BetaInteropApi
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create

internal actual fun platformHttpClient(): HttpClient = HttpClient(Darwin) {
    // Bemerkt eine tote Verbindung, wenn der Server nicht auf den Ping antwortet
    install(WebSockets) { pingIntervalMillis = 10_000 }
}

class IosStore(private val defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults) : Store {
    /** Die bisherige iOS-App hat die Anmeldung als `Data` abgelegt, daher beide Formen lesen. */
    @OptIn(BetaInteropApi::class)
    override fun string(key: String): String? = defaults.stringForKey(key)
        ?: defaults.dataForKey(key)?.let { NSString.create(it, NSUTF8StringEncoding)?.toString() }

    override fun bool(key: String): Boolean? =
        if (defaults.objectForKey(key) == null) null else defaults.boolForKey(key)

    override fun set(key: String, value: String?) = defaults.setObject(value, key)
    override fun set(key: String, value: Boolean) = defaults.setBool(value, key)
}
