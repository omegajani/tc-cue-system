package com.tccue.app

import android.app.Application
import kotlinx.coroutines.MainScope

/** Lebt so lange wie der Prozess, damit das Mithören die Oberfläche überdauert. */
class QLystApplication : Application() {
    private val scope = MainScope()
    val platform by lazy { AndroidPlatform(this, scope) { client.testServer(it) != null } }
    private val client by lazy { ShowClient(scope, AndroidStore(this)) }
    val runtime by lazy { ShowRuntime(client, platform, scope) }
}
