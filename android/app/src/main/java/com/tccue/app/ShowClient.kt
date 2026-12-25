package com.tccue.app

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.http.HttpMethod
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Verbindung zum QLyst-Server: Timecode und Cues per WebSocket, Show und Aufgaben per HTTP.
 * Verbindet sich nach Abbrüchen selbst neu.
 *
 * Alles läuft im übergebenen [scope] (Hauptthread). Nur das Lesen der Nachrichten nicht:
 * Es legt den Timecode in [latest] ab, und die Anzeige holt ihn sich im eigenen Takt. So
 * läuft sie ruhig, auch wenn die Nachrichten stoßweise ankommen.
 */
class ShowClient internal constructor(
    private val scope: CoroutineScope,
    private val http: HttpClient,
    val store: Store,
) {
    constructor(scope: CoroutineScope, store: Store) : this(scope, serverHttpClient(), store)

    private val _connection = MutableStateFlow(ConnectionState.DISCONNECTED)
    private val _currentTc = MutableStateFlow(Timecode.NONE)
    private val _currentCue = MutableStateFlow<Cue?>(null)
    private val _nextCue = MutableStateFlow<Cue?>(null)
    private val _currentPosition = MutableStateFlow<ShowPosition?>(null)
    private val _activeShow = MutableStateFlow<Show?>(null)
    private val _gewerkPositions = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private val _masterData = MutableStateFlow(MasterData.stored(store) ?: MasterData())
    private val _viewer = MutableStateFlow(Viewer(blocked = true))
    private val _access = MutableStateFlow(Access.stored(store))
    private val _isGated = MutableStateFlow(store.bool(Keys.GATED))
    private val _triggered = MutableStateFlow<Set<String>>(emptySet())
    private val _lastError = MutableStateFlow<String?>(null)

    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()
    val currentTc: StateFlow<String> = _currentTc.asStateFlow()
    val currentCue: StateFlow<Cue?> = _currentCue.asStateFlow()
    val nextCue: StateFlow<Cue?> = _nextCue.asStateFlow()
    val currentPosition: StateFlow<ShowPosition?> = _currentPosition.asStateFlow()

    /** Aktive Show, gefiltert auf das eingestellte Gewerk. */
    val activeShow: StateFlow<Show?> = _activeShow.asStateFlow()

    /** Crew-Positionen je Gewerk, wie am Server gepflegt. */
    val gewerkPositions: StateFlow<Map<String, List<String>>> = _gewerkPositions.asStateFlow()

    /** Damit die Oberfläche neue Gewerke und Zeiten sofort zeigt. */
    val masterData: StateFlow<MasterData> = _masterData.asStateFlow()
    val viewer: StateFlow<Viewer> = _viewer.asStateFlow()
    val access: StateFlow<Access?> = _access.asStateFlow()

    /**
     * Zugangsschutz am Server aktiv? `null`, solange noch nie abgefragt. Wird gemerkt, damit
     * ein Funkloch beim Start die Cues nicht ausblendet.
     */
    val isGated: StateFlow<Boolean?> = _isGated.asStateFlow()

    /** Aufgabenlisten, die in diesem Durchlauf schon fällig wurden (bleiben, bis sie erledigt sind). */
    val triggeredChecklistIds: StateFlow<Set<String>> = _triggered.asStateFlow()
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /** Eintrag, zu dem die Live-Ansicht springen soll (Tipp auf das Banner). Leer = aktueller Cue. */
    val focusRequest = MutableStateFlow<String?>(null)

    var onCueFire: ((Cue) -> Unit)? = null

    /** Bei gesperrtem Handy sieht niemand die Anzeige: seltener auffrischen, spart Akku. */
    var isInBackground = false

    var serverUrl = ""
        private set

    /** Ungefilterte Show und Cue: Aufgabenlisten hängen auch an Cues anderer Gewerke. */
    private var serverShow: Show? = null
    private var serverCue: Cue? = null

    private var socketJob: Job? = null
    private var reconnectJob: Job? = null
    private var reconnectDelay = FIRST_RECONNECT

    @Volatile
    private var latest = TcUpdate(Timecode.NONE)

    init {
        MasterData.use(_masterData.value)
        refreshViewer()
    }

    // MARK: Verbindung

    fun connect(url: String) {
        val address = url.trim().trimEnd('/')
        if (address == serverUrl && _connection.value != ConnectionState.DISCONNECTED) return
        serverUrl = address
        _lastError.value = null
        reconnectNow()
    }

    /**
     * Nach dem Entsperren ist die alte Verbindung oft tot, meldet aber keinen Fehler.
     * Deshalb frisch verbinden statt auf den nächsten Ping zu warten.
     */
    fun reconnectAfterBackground() {
        if (_connection.value == ConnectionState.DISCONNECTED && reconnectJob == null) return
        reconnectNow()
    }

    fun disconnect() {
        pause()
        _currentCue.value = null
        _nextCue.value = null
        _currentPosition.value = null
        serverCue = null
        _lastError.value = null
    }

    /** Verbindung ruhen lassen, die zuletzt gezeigten Cues bleiben stehen. Weiter mit [connect]. */
    fun pause() {
        reconnectJob?.cancel()
        reconnectJob = null
        socketJob?.cancel()
        socketJob = null
        clearTimecode()
        _connection.value = ConnectionState.DISCONNECTED
    }

    private fun reconnectNow() {
        reconnectDelay = FIRST_RECONNECT
        reconnectJob?.cancel()
        reconnectJob = null
        openSocket()
    }

    private fun openSocket() {
        socketJob?.cancel()
        val address = ServerAddress(serverUrl)
        if (!address.isValid) {
            _connection.value = ConnectionState.DISCONNECTED
            _lastError.value = "Ungültige Server-Adresse"
            return
        }
        _connection.value = ConnectionState.CONNECTING
        socketJob = scope.launch {
            val error = runSocket(address)
            connectionLost(error)
        }
    }

    /** Läuft, solange die Verbindung steht. Liefert den Grund für das Ende. */
    private suspend fun runSocket(address: ServerAddress): String {
        var isOpen = false
        try {
            // Direkt nach dem Aufwachen ist das WLAN oft noch nicht bereit; der Verbindungsaufbau
            // hängt dann ohne Fehlermeldung. Nach 5 s abbrechen und neu versuchen.
            val session = withTimeoutOrNull(CONNECT_TIMEOUT) { http.webSocketSession(address.webSocket) }
                ?: return "Server antwortet nicht"
            isOpen = true
            try {
                _connection.value = ConnectionState.CONNECTED
                _lastError.value = null
                reconnectDelay = FIRST_RECONNECT
                scope.launch { reloadShow() }
                scope.launch { loadConfig() }
                coroutineScope {
                    val display = launch { refreshDisplay() }
                    withContext(Dispatchers.Default) {
                        for (frame in session.incoming) if (frame is Frame.Text) receive(frame.readText())
                    }
                    display.cancel()
                }
            } finally {
                session.cancel()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Text folgt unten, die Meldungen der Systeme sind nicht verständlich
        }
        return if (isOpen) "Verbindung unterbrochen" else "Server nicht erreichbar"
    }

    private fun connectionLost(error: String) {
        socketJob = null
        clearTimecode()
        _lastError.value = error
        _connection.value = ConnectionState.DISCONNECTED
        val wait = reconnectDelay
        reconnectDelay = minOf(reconnectDelay * 1.5, LAST_RECONNECT)
        reconnectJob = scope.launch {
            delay(wait)
            openSocket()
        }
    }

    private fun clearTimecode() {
        latest = TcUpdate(Timecode.NONE)
        _currentTc.value = Timecode.NONE
    }

    /** Nicht im Hauptthread. */
    private fun receive(text: String) {
        val event = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (event["type"]?.jsonPrimitive?.content) {
            "TC_UPDATE" -> runCatching { json.decodeFromJsonElement<TcUpdate>(event) }.onSuccess { latest = it }
            "CUE_FIRE" -> runCatching { json.decodeFromJsonElement<CueFire>(event) }.onSuccess {
                // Kommt vor dem passenden TC_UPDATE. Ohne diese Zeile spränge die Anzeige kurz zurück.
                latest = latest.copy(tc = it.tc, currentCue = it.cue, nextCue = it.nextCue)
                scope.launch { cueFired(it) }
            }
            // Andere Show geladen (von Hand oder automatisch vom Tonstack)
            "CONFIG_CHANGED" -> {
                scope.launch { reloadShow() }
                scope.launch { loadConfig() }
            }
            "SHOW_RESET" -> scope.launch {
                _triggered.value = emptySet()
                reloadShow()
            }
        }
    }

    private suspend fun refreshDisplay() {
        while (true) {
            val update = latest
            _currentTc.value = update.tc
            _currentPosition.value = update.currentPosition
            // Vor der ersten Nachricht nichts überschreiben
            if (update.tc != Timecode.NONE || update.nextCue != null) showCues(update.currentCue, update.nextCue, update.tc)
            delay(if (isInBackground) 500.milliseconds else 40.milliseconds)
        }
    }

    // MARK: Cues

    private fun cueFired(event: CueFire) {
        showCues(event.cue, event.nextCue, event.tc)
        // Kein Alarm für Cues anderer Gewerke
        if (_viewer.value.sees(event.cue.gewerk, event.cue.positions)) onCueFire?.invoke(event.cue)
    }

    private fun showCues(current: Cue?, next: Cue?, tc: String) {
        serverCue = current
        if (_viewer.value.showsEverything) {
            _currentCue.value = current
            _nextCue.value = next
        } else {
            val (ownCurrent, ownNext) = Viewer.around(tc, _activeShow.value?.cues.orEmpty())
            _currentCue.value = ownCurrent
            _nextCue.value = ownNext
        }
    }

    /**
     * Alle Cues der Show, auch die anderer Gewerke. Nur um Aufgabenlisten einzuordnen,
     * die an einem ausgeblendeten Cue hängen.
     */
    val allCues: List<Cue> get() = serverShow?.cues.orEmpty()

    suspend fun reloadShow() {
        val reply = http.call(ServerAddress(serverUrl).http("/api/shows/active")) ?: return
        val show = reply.decode<Show>() ?: return
        if (show.id != serverShow?.id) _triggered.value = emptySet()
        serverShow = show
        applyFilter()
        // Steht der Timecode, kommt vom Server nichts, was den nächsten Cue auslöst
        latest.let { showCues(it.currentCue, it.nextCue, it.tc) }
        updateTriggeredChecklists()
    }

    private fun applyFilter() {
        _activeShow.value = serverShow?.let(_viewer.value::filter)
    }

    // MARK: Anmeldung

    /** Anmeldung nötig: kein Passwort eingegeben oder noch keine Position gewählt. */
    val needsLogin: Boolean get() = needsLogin(_isGated.value, _viewer.value)

    fun positions(gewerk: String?): List<String> {
        if (gewerk == null) return emptyList()
        return _gewerkPositions.value[gewerk] ?: Gewerk.all.firstOrNull { it.id == gewerk }?.positions.orEmpty()
    }

    fun choose(gewerk: String, position: String = "") {
        Viewer(gewerk, position).store(store)
        refreshViewer()
    }

    private fun refreshViewer() {
        val access = Access.stored(store)
        _access.value = access
        var next = Viewer.stored(store)
        if (_isGated.value != false) next = access?.limit(next) ?: Viewer(blocked = true)
        if (next == _viewer.value) return
        _viewer.value = next
        applyFilter()
        latest.let { showCues(it.currentCue, it.nextCue, it.tc) }
    }

    /** `null` bei Erfolg, sonst der Text für den Nutzer. */
    suspend fun login(password: String): String? {
        val body = json.encodeToString(mapOf("password" to password))
        val reply = http.call(ServerAddress(serverUrl).http("/api/config/login"), HttpMethod.Post, body)
        if (reply?.status == 401) return "Passwort nicht erkannt."
        val access = reply?.decode<Access>() ?: return "Server nicht erreichbar."
        Access.store(access, store)
        choose(access.gewerk ?: "")
        return null
    }

    fun logout() {
        Access.store(null, store)
        choose("")
    }

    private suspend fun loadConfig() {
        while (true) {
            val reply = http.call(ServerAddress(serverUrl).http("/api/config"))
            val config = reply?.decode<ServerConfig>()
            if (config != null) {
                useMasterData(_masterData.value.updatedFrom(reply.body))
                _gewerkPositions.value = config.gewerkPositions.orEmpty()
                val gated = config.access?.gated ?: false
                if (gated != _isGated.value) {
                    _isGated.value = gated
                    store.set(Keys.GATED, gated)
                    refreshViewer()
                }
                return
            }
            // Ohne diese Angabe bleiben die Cues ausgeblendet, also dranbleiben
            if (_isGated.value != null || _connection.value != ConnectionState.CONNECTED) return
            delay(3.seconds)
        }
    }

    private fun useMasterData(data: MasterData) {
        if (data == _masterData.value) return
        MasterData.use(data)
        store.set(Keys.MASTER_DATA, json.encodeToString(data))
        _masterData.value = data
    }

    // MARK: Aufgaben

    /** Erste fällige Aufgabenliste, die noch offene Punkte hat. */
    val openChecklist: Checklist?
        get() = _activeShow.value?.checklists?.firstOrNull {
            it.id in _triggered.value && !it.isComplete && it.items.isNotEmpty()
        }

    fun updateTriggeredChecklists(time: Instant = Clock.System.now()) {
        val show = serverShow ?: return
        _triggered.value += ChecklistSchedule.dueIds(show, serverCue, time)
    }

    /**
     * Abhaken im Banner: vorher frisch holen, damit Haken anderer Geräte erhalten bleiben.
     * Der Server ersetzt beim Speichern alle Punkte.
     */
    suspend fun checkFromBanner(checklistId: String, itemId: String) {
        reloadShow()
        setChecklistItem(checklistId, itemId, checked = true)
    }

    suspend fun setChecklistItem(checklistId: String, itemId: String, checked: Boolean) {
        val show = serverShow ?: return
        val old = show.checklists?.firstOrNull { it.id == checklistId } ?: return
        val new = old.copy(items = old.items.map { if (it.id == itemId) it.copy(checked = checked) else it })
        if (new == old) return
        serverShow = show.copy(checklists = show.checklists.map { if (it.id == checklistId) new else it })
        applyFilter()

        val url = ServerAddress(serverUrl).http("/api/shows/${show.id}/checklists/$checklistId")
        val reply = http.call(url, HttpMethod.Put, json.encodeToString(new))
        if (reply?.isOk == true) return
        _lastError.value = "Aufgabe konnte nicht gespeichert werden"
        reloadShow()
    }

    // MARK: Verbindung testen

    /** Timecode des Servers, `null` wenn er nicht erreichbar ist. */
    suspend fun testServer(url: String): String? {
        val address = ServerAddress(url)
        if (!address.isValid) return null
        return http.call(address.http("/api/health"), timeoutMillis = 5_000)?.decode<Health>()?.takeIf { it.ok }?.tc
    }

    companion object {
        private val CONNECT_TIMEOUT = 5.seconds
        private val FIRST_RECONNECT = 2.seconds
        private val LAST_RECONNECT = 30.seconds

        fun needsLogin(isGated: Boolean?, viewer: Viewer) = isGated == true && viewer.blocked
    }
}
