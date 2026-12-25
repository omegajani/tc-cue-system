package com.tccue.app

import com.sun.net.httpserver.HttpServer
import io.ktor.http.HttpMethod
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** Adresse des Testservers, gesetzt von `scripts/test-android.sh`. Ohne sie entfallen diese Tests. */
private fun testServer(): String? = System.getenv("QLYST_TEST_SERVER")

private class FakePlatform : Platform {
    val calls = mutableListOf<String>()
    var isRunning = false
    override val problem = MutableStateFlow<PlatformProblem?>(null)
    override val servers = MutableStateFlow(emptyList<DiscoveredServer>())
    override fun keepRunning() { isRunning = true }
    override fun stopRunning() { isRunning = false }
    override fun showBanner(banner: Banner, changed: Boolean) { if (changed) calls += "banner" }
    override fun hideBanner() { calls += "weg" }
    override fun alarm() { calls += "alarm" }
    override fun notifyCue(cue: Cue) { calls += "cue ${cue.id}" }
    override fun notifyStopped() { calls += "beendet" }
    override fun clearNotifications() = Unit
    override suspend fun requestNotifications() = true
    override fun startDiscovery() = Unit
    override fun stopDiscovery() = Unit
}

class ServerTest {
    private val http = serverHttpClient()

    /** Echter Server, echte Zeit, alles in einem Thread wie in der App. */
    private fun live(test: suspend CoroutineScope.(String) -> Unit) {
        val server = testServer() ?: return
        runTest(timeout = 90.seconds) {
            withContext(Dispatchers.Default.limitedParallelism(1)) {
                val scope = CoroutineScope(coroutineContext + Job())
                try { scope.test(server) } finally { scope.cancel() }
            }
        }
    }

    private suspend fun waitFor(what: String, limit: Duration = 6.seconds, condition: () -> Boolean) {
        val end = Clock.System.now() + limit
        while (!condition()) {
            assertTrue(Clock.System.now() < end, "Zeit abgelaufen: $what")
            delay(40.milliseconds)
        }
    }

    private suspend fun simulator(server: String, action: String, tc: String? = null) {
        val body = if (tc == null) "{}" else """{"tc":"$tc"}"""
        assertTrue(http.call("http://$server/api/simulator/$action", HttpMethod.Post, body)?.isOk == true)
    }

    private fun ids(client: ShowClient) = client.activeShow.value?.cues.orEmpty().map { it.id }

    @Test
    fun anmeldungUndFilter() = live { server ->
        val store = MemoryStore()
        val client = ShowClient(this, http, store)
        val alarms = mutableListOf<String>()
        client.onCueFire = { alarms += it.id }
        simulator(server, "stop")
        client.connect(server)
        waitFor("Show und Zugangsschutz") { client.activeShow.value != null && client.isGated.value == true }
        assertTrue(client.needsLogin)
        assertEquals(emptyList(), ids(client))

        simulator(server, "start")
        simulator(server, "seek", "00:00:19:00")
        waitFor("Timecode") { client.currentTc.value > "00:00:21" && client.currentTc.value < "00:01" }
        assertNull(client.currentCue.value, "Ohne Anmeldung kein Cue")
        assertEquals(emptyList(), alarms, "Ohne Anmeldung kein Alarm")

        assertEquals("Passwort nicht erkannt.", client.login("falsch"))
        assertTrue(client.needsLogin)

        assertNull(client.login("test-ton"))
        assertTrue(client.needsLogin, "Erst Position wählen")
        assertEquals(listOf("Monitor", "FOH", "Radioraum", "Extra"), client.positions("ton"))
        client.choose("ton", "Radioraum")
        assertEquals(listOf("allg", "radio", "ton"), ids(client))
        client.choose("licht")
        assertTrue(client.needsLogin, "Anderes Gewerk ist nicht freigegeben")

        client.logout()
        assertTrue(client.needsLogin)
        assertNull(client.currentCue.value)

        assertNull(client.login("test-ton-meister"))
        assertEquals(listOf("allg", "radio", "foh", "ton"), ids(client))

        assertNull(client.login("test-admin"))
        assertEquals(5, ids(client).size)
        client.choose("ton", "FOH")
        assertEquals(listOf("allg", "foh", "ton"), ids(client))
        assertFalse(store.values.values.any { "test-" in it.toString() }, "Passwort nicht speichern")

        val restarted = ShowClient(this, http, store)
        assertFalse(restarted.needsLogin, "Nach Neustart angemeldet")
        assertEquals("FOH", restarted.viewer.value.position)
        simulator(server, "stop")
    }

    @Test
    fun cuesUndAufgabenDerEigenenPosition() = live { server ->
        val client = ShowClient(this, http, MemoryStore())
        val alarms = mutableListOf<String>()
        client.onCueFire = { alarms += it.id }
        simulator(server, "stop")
        client.connect(server)
        waitFor("Zugangsschutz") { client.isGated.value == true }
        client.login("test-ton")
        client.choose("ton", "Radioraum")
        waitFor("Show") { ids(client).size == 3 }
        for (item in listOf("a", "a2")) client.setChecklistItem("lr", item, false)

        simulator(server, "start")
        simulator(server, "seek", "00:00:19:00")
        waitFor("Alarm beim eigenen Cue") { alarms == listOf("allg", "radio") }
        assertEquals("radio", client.currentCue.value?.id)
        assertEquals("ton", client.nextCue.value?.id, "FOH und Licht überspringen")

        simulator(server, "seek", "00:00:39:00")
        waitFor("Licht-Cue vorbei") { client.currentTc.value > "00:00:41" }
        assertEquals(listOf("allg", "radio"), alarms, "Kein Alarm bei Licht-Cue")
        assertEquals("radio", client.currentCue.value?.id)
        client.updateTriggeredChecklists()
        assertEquals("lr", client.openChecklist?.id, "Liste hängt an fremdem Cue")

        // Anderes Gerät hakt ab, danach dieses über das Banner
        val other = ShowClient(this, http, MemoryStore())
        other.connect(server)
        waitFor("Zweites Gerät") { other.isGated.value == true }
        other.login("test-admin")
        waitFor("Show am zweiten Gerät") { other.activeShow.value != null }
        other.setChecklistItem("lr", "a", true)
        client.checkFromBanner("lr", "a2")
        client.reloadShow()
        val list = client.activeShow.value?.checklists?.single()
        assertTrue(list?.isComplete == true, "Haken des anderen Geräts bleibt")
        assertEquals("ton", list.gewerk)
        assertEquals(listOf("Radioraum"), list.positions)
        assertNull(client.openChecklist)
        simulator(server, "stop")
    }

    /** Frisch gestarteter Server, auf dem noch nie Timecode lief: Er meldet dann gar nichts. */
    @Test
    fun naechsterCueAuchOhneTimecode() = runTest {
        val show = Show("s", "S", cues = listOf(Cue("fremd", "00:00:05:00", gewerk = "licht"), Cue("eigen", "00:00:10:00")))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/shows/active") { exchange ->
            val body = json.encodeToString(show).toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val store = MemoryStore()
            store.set(Keys.GATED, false)
            store.set(Keys.GEWERK, "ton")
            val client = ShowClient(backgroundScope, http, store)
            client.connect("127.0.0.1:${server.address.port}")
            withContext(Dispatchers.Default) { client.reloadShow() } // echte Zeit
            assertEquals("eigen", client.nextCue.value?.id)
        } finally {
            server.stop(0)
        }
    }

    private suspend fun CoroutineScope.runtime(server: String): Pair<ShowRuntime, FakePlatform> {
        val client = ShowClient(this, http, MemoryStore())
        val platform = FakePlatform()
        val runtime = ShowRuntime(client, platform, this)
        client.connect(server)
        waitFor("Zugangsschutz") { client.isGated.value == true }
        client.login("test-admin")
        waitFor("Show") { client.activeShow.value != null }
        client.setChecklistItem("lr", "a", true)
        client.setChecklistItem("lr", "a2", true)
        client.setChecklistItem("ll", "b", true) // offene Aufgaben verlängern das Mithören
        return runtime to platform
    }

    private suspend fun ShowRuntime.runTimecode(server: String, from: String) {
        simulator(server, "start")
        simulator(server, "seek", from)
        waitFor("laufender Timecode") { client.currentTc.value > from && client.currentTc.value < "00:05" }
        repeat(4) { tick(Clock.System.now()); delay(600.milliseconds) }
        assertTrue(isTimecodeRunning.value)
    }

    @Test
    fun mithoerenEndetNachDemLetztenCueAuchWennZurueckgespultWird() = live { server ->
        val (runtime, platform) = runtime(server)
        assertFalse(runtime.listening.value.isOn, "Nie von selbst starten")
        runtime.startListening()
        assertTrue(platform.isRunning)
        runtime.runTimecode(server, "00:00:51:00")
        simulator(server, "pause")
        simulator(server, "seek", "00:00:00:00")
        waitFor("zurückgespult") { runtime.client.currentTc.value < "00:00:01" }

        val now = Clock.System.now()
        runtime.tick(now + 1.seconds)
        assertFalse(runtime.isTimecodeRunning.value, "Zurückspulen ist kein laufender Timecode")
        runtime.tick(now + 4.minutes)
        assertTrue(runtime.listening.value.isOn)
        runtime.tick(now + 6.minutes)
        assertFalse(runtime.listening.value.isOn)
        assertFalse(platform.isRunning)
        assertEquals("weg", platform.calls.last(), "Show war fertig, keine Mitteilung")
        simulator(server, "stop")
    }

    @Test
    fun mithoerenMeldetSichWennEsInDerPauseEndet() = live { server ->
        val (runtime, platform) = runtime(server)
        runtime.startListening()
        runtime.runTimecode(server, "00:00:11:00")
        simulator(server, "pause")
        delay(300.milliseconds)
        val now = Clock.System.now()
        runtime.tick(now + 44.minutes)
        assertTrue(runtime.listening.value.isOn)
        waitFor("neu verbunden nach Lücke im Takt") { runtime.client.connection.value == ConnectionState.CONNECTED }
        runtime.tick(now + 46.minutes)
        assertFalse(runtime.listening.value.isOn)
        assertEquals("beendet", platform.calls.last())
        simulator(server, "stop")
    }

    @Test
    fun bannerWirdNurBeiBedarfErneuert() = live { server ->
        val (runtime, platform) = runtime(server)
        runtime.startListening()
        runtime.runTimecode(server, "00:00:11:00")
        platform.calls.clear()
        repeat(5) { runtime.tick(Clock.System.now()); delay(600.milliseconds) }
        assertEquals(emptyList(), platform.calls, "Laufender Timecode allein ist kein Grund")
        simulator(server, "seek", "00:00:20:10")
        waitFor("nächster Cue") { runtime.client.currentCue.value?.id == "radio" }
        runtime.tick(Clock.System.now())
        assertEquals("banner", platform.calls.last())
        simulator(server, "stop")
    }

    @Test
    fun alarmImHintergrundNurBeimMithoeren() = live { server ->
        val (runtime, platform) = runtime(server)
        runtime.client.store.set(Keys.CUE_ALERT, true)
        runtime.client.store.set(Keys.SERVER, server)
        runtime.start()
        runtime.setInBackground(true)
        simulator(server, "start")
        simulator(server, "seek", "00:00:09:12")
        waitFor("Cue 1") { runtime.client.currentCue.value?.id == "allg" }
        delay(200.milliseconds)
        assertEquals(emptyList(), platform.calls)

        runtime.startListening()
        simulator(server, "seek", "00:00:19:12")
        waitFor("Alarm") { "alarm" in platform.calls }
        assertTrue("cue radio" in platform.calls)
        runtime.client.logout()
        waitFor("Abmelden beendet Mithören") { !runtime.listening.value.isOn }
        simulator(server, "stop")
    }

    @Test
    fun ohneMithoerenRuhtDieVerbindungImHintergrund() = live { server ->
        val (runtime, _) = runtime(server)
        runtime.client.store.set(Keys.SERVER, server)
        runtime.setInBackground(true)
        runtime.tick(Clock.System.now() + 31.seconds)
        assertEquals(ConnectionState.DISCONNECTED, runtime.client.connection.value)
        runtime.setInBackground(false)
        waitFor("wieder verbunden") { runtime.client.connection.value == ConnectionState.CONNECTED }
    }

    @Test
    fun unerreichbarerServer() = live { server ->
        val client = ShowClient(this, http, MemoryStore())
        assertNull(client.testServer("127.0.0.1:1"))
        assertTrue(client.testServer(server) != null)
        client.connect("127.0.0.1:1")
        waitFor("Fehler") { client.lastError.value == "Server nicht erreichbar" }
        assertEquals("Server nicht erreichbar.", client.login("test-admin"))
        client.connect(server)
        waitFor("Verbunden") { client.connection.value == ConnectionState.CONNECTED }
    }
}
