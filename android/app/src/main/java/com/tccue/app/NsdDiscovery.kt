package com.tccue.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.qlyst.shared.DiscoveredServer
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Findet QLyst-Server im Netzwerk via mDNS (_tccue._tcp).
 *
 * mDNS-Caches können veraltete Einträge liefern (z. B. die IP aus einem früheren Netzwerk).
 * Deshalb wird jeder Kandidat erst mit [isServer] geprüft, bevor er in der Liste landet.
 */
class NsdDiscovery(
    context: Context,
    private val scope: CoroutineScope,
    private val isServer: suspend (String) -> Boolean,
) {
    private val manager = context.getSystemService(NsdManager::class.java)
    private var job: Job? = null

    val servers = MutableStateFlow<List<DiscoveredServer>>(emptyList())

    fun start() {
        if (job != null) return
        job = scope.launch {
            coroutineScope {
                // NsdManager kann nur einen Eintrag zur Zeit auflösen, daher nacheinander
                services().collect { service ->
                    val info = resolve(service) ?: resolve(service) ?: return@collect
                    launch { addReachable(info) }
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        servers.value = emptyList()
    }

    private suspend fun addReachable(info: NsdServiceInfo) {
        // IP aus dem TXT-Eintrag (vom Server gemeldet) und die aufgelöste: beide können alt sein
        val port = info.attributes["port"]?.let { String(it).toIntOrNull() } ?: info.port
        val hosts = listOfNotNull(info.attributes["ip"]?.let { String(it) }, resolvedHost(info))
        for (host in hosts.distinct()) {
            if (host.isEmpty() || ":" in host) continue // IPv6 erstmal außen vor
            val url = "$host:$port"
            if (!isServer(url)) continue
            servers.update { known -> if (known.any { it.url == url }) known else known + DiscoveredServer("QLyst", url) }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvedHost(info: NsdServiceInfo): String? = info.host?.hostAddress

    private fun services() = callbackFlow {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) { close() }
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        manager.discoverServices("_tccue._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            try {
                manager.stopServiceDiscovery(listener)
            } catch (_: IllegalArgumentException) {
                // Suche war schon beendet
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(service: NsdServiceInfo): NsdServiceInfo? = suspendCancellableCoroutine { result ->
        manager.resolveService(service, object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) { if (result.isActive) result.resume(info) }
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) { if (result.isActive) result.resume(null) }
        })
    }
}
