import Foundation

/// Connects to the TC-Cue WebSocket server.
/// Automatically reconnects on disconnect with exponential backoff.
///
/// Architecture:
/// - WS receive runs on a background thread (Task.detached) so iOS networking
///   doesn't contend with the main actor.
/// - TC display updates are driven by a 25 fps timer on the main actor so the
///   display is always smooth regardless of TCP burst delivery patterns.
/// - CUE_FIRE is dispatched to the main actor immediately.
@MainActor
final class TCWSClient: ObservableObject {
    @Published var connectionState: ConnectionState = .disconnected
    @Published var previousCue: CueModel?
    @Published var currentCue: CueModel?
    @Published var nextCue: CueModel?
    @Published var currentPosition: ShowPositionModel?
    /// Aktive Show, gefiltert auf das eingestellte Gewerk.
    @Published private(set) var activeShow: ShowModel?
    /// Crew-Positionen je Gewerk, wie am Server gepflegt.
    @Published private(set) var gewerkPositions: [String: [String]] = [:]
    /// Damit die Oberfläche neue Gewerke und Zeiten sofort zeigt.
    @Published private(set) var masterData = MasterData.current
    @Published private(set) var viewer = Viewer(blocked: true)
    @Published private(set) var access = Access.stored
    /// Zugangsschutz am Server aktiv? `nil`, solange noch nie abgefragt. Wird gemerkt, damit
    /// ein Funkloch beim Start die Cues nicht ausblendet.
    @Published private(set) var isGated = UserDefaults.standard.object(forKey: "serverGated") as? Bool
    @Published var currentTc: String = "--:--:--:--"
    @Published var lastError: String?
    /// Aufgabenlisten, die in diesem Durchlauf schon fällig wurden (bleiben sichtbar, bis sie erledigt sind).
    @Published private(set) var triggeredChecklistIds: Set<String> = []
    /// Eintrag, zu dem die Live-Ansicht springen soll (Tipp auf die Live Activity).
    @Published var focusRequest: String?

    var onCueFire: ((CueModel, CueModel?) -> Void)?
    /// Bei gesperrtem Handy sieht niemand die Anzeige: seltener auffrischen, spart Akku.
    var isInBackground = false

    /// Ungefilterte Show und Cue: Aufgabenlisten hängen auch an Cues anderer Gewerke.
    private var serverShow: ShowModel?
    private var serverCue: CueModel?
    private var task: URLSessionWebSocketTask?
    private var receiveTask: Task<Void, Never>?
    private var displayTask: Task<Void, Never>?
    private var heartbeatTask: Task<Void, Never>?
    private var reconnectTask: Task<Void, Never>?
    private var connectTimeoutTask: Task<Void, Never>?
    private var reconnectDelay: TimeInterval = 2
    private(set) var serverURL: String = ""
    private var wsDelegate: WSOpenDelegate?

    // Thread-safe snapshot written by background receive task,
    // read by the main-actor display timer.
    private let snapshot = TCSnapshot()

    init() { refreshViewer() }

    // MARK: - Public API

    static var defaultServerURL: String { ServerAddress.stored }

    func connect(serverURL: String) {
        let normalizedURL = serverURL
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        if self.serverURL == normalizedURL, connectionState != .disconnected { return }
        self.serverURL = normalizedURL
        lastError = nil
        reconnectDelay = 2
        reconnectTask?.cancel()
        openSocket()
    }

    /// Nach dem Entsperren ist die alte Verbindung oft tot, meldet aber keinen Fehler.
    /// Deshalb frisch verbinden statt auf den nächsten Ping zu warten.
    func reconnectAfterBackground() {
        guard connectionState != .disconnected || reconnectTask != nil else { return }
        reconnectDelay = 2
        reconnectTask?.cancel()
        openSocket()
    }

    func disconnect() {
        reconnectTask?.cancel()
        reconnectTask = nil
        connectTimeoutTask?.cancel()
        receiveTask?.cancel()
        displayTask?.cancel()
        heartbeatTask?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        task = nil
        wsDelegate = nil
        previousCue = nil
        currentCue = nil
        serverCue = nil
        nextCue = nil
        currentPosition = nil
        currentTc = "--:--:--:--"
        connectionState = .disconnected
    }

    // MARK: - Socket Lifecycle

    private func openSocket() {
        let host = serverURL
            .replacingOccurrences(of: "http://",  with: "")
            .replacingOccurrences(of: "https://", with: "")
            .replacingOccurrences(of: "ws://",    with: "")
            .replacingOccurrences(of: "wss://",   with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !host.isEmpty, let url = URL(string: "ws://\(host)/") else {
            lastError = "Ungültige Server-Adresse"
            return
        }

        receiveTask?.cancel()
        displayTask?.cancel()
        heartbeatTask?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        connectionState = .connecting

        let delegate = WSOpenDelegate { [weak self] in
            Task { @MainActor [weak self] in
                guard let self, self.connectionState == .connecting else { return }
                self.connectionState = .connected
                self.lastError = nil
                self.reconnectDelay = 2
                self.startDisplayTimer()
                Task { await self.reloadShow() }
                Task { await self.loadConfig() }
            }
        }
        wsDelegate = delegate
        let session = URLSession(configuration: .default, delegate: delegate, delegateQueue: nil)
        let newTask = session.webSocketTask(with: url)
        task = newTask
        newTask.resume()
        startHeartbeat(for: newTask)
        startConnectTimeout(for: newTask)

        // Receive on a background thread — not the main actor
        let snap = snapshot
        receiveTask = Task.detached { [weak self] in
            await TCWSClient.receiveLoop(task: newTask, snapshot: snap, client: self)
        }
    }

    func reloadShow() async {
        guard let url = httpURL(path: "/api/shows/active") else { return }
        do {
            let (data, response) = try await URLSession.shared.data(from: url)
            guard let http = response as? HTTPURLResponse, http.statusCode == 200 else { return }
            let show = try JSONDecoder().decode(ShowModel.self, from: data)
            if show.id != serverShow?.id { triggeredChecklistIds = [] }
            serverShow = show
            applyFilter()
            updateTriggeredChecklists()
        } catch {
            lastError = error.localizedDescription
        }
    }

    func positions(for gewerk: String?) -> [String] {
        guard let gewerk else { return [] }
        return gewerkPositions[gewerk] ?? Gewerk.all.first { $0.id == gewerk }?.positions ?? []
    }

    /// Alle Cues der Show, auch die anderer Gewerke. Nur um Aufgabenlisten einzuordnen,
    /// die an einem ausgeblendeten Cue hängen.
    var allCues: [CueModel] { serverShow?.cues ?? [] }

    /// Geändertes Gewerk aus den Einstellungen übernehmen.
    func refreshViewer() {
        let access = Access.stored
        if access != self.access { self.access = access }

        var next = Viewer.stored
        if isGated != false {
            next = access?.limit(next) ?? Viewer(blocked: true)
        }
        guard next != viewer else { return }
        viewer = next
        applyFilter()
        let s = snapshot.read()
        showCues(current: s.cur, next: s.next, tc: s.tc)
    }

    /// Anmeldung nötig: kein Passwort eingegeben oder noch keine Position gewählt.
    var needsLogin: Bool { isGated == true && viewer.blocked }

    enum LoginError: LocalizedError {
        case wrongPassword, unreachable

        var errorDescription: String? {
            switch self {
            case .wrongPassword: "Passwort nicht erkannt."
            case .unreachable: "Server nicht erreichbar."
            }
        }
    }

    func login(password: String) async throws {
        guard let url = httpURL(path: "/api/config/login") else { throw LoginError.unreachable }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 8
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(["password": password])
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse
        else { throw LoginError.unreachable }
        if http.statusCode == 401 { throw LoginError.wrongPassword }
        guard http.statusCode == 200, let access = try? JSONDecoder().decode(Access.self, from: data) else {
            throw LoginError.unreachable
        }
        Viewer(gewerk: access.gewerk ?? "").store()
        Access.stored = access
        refreshViewer()
    }

    func logout() {
        Access.stored = nil
        Viewer().store()
        refreshViewer()
    }

    private func applyFilter() {
        let filtered = serverShow.map(viewer.filter)
        if filtered != activeShow { activeShow = filtered }
    }

    private func showCues(current: CueModel?, next: CueModel?, tc: String) {
        serverCue = current
        var (current, next) = (current, next)
        if !viewer.showsEverything {
            (current, next) = Viewer.around(tc, in: activeShow?.cues ?? [])
        }
        if current != currentCue { currentCue = current }
        if next != nextCue { nextCue = next }
    }

    private func loadConfig() async {
        guard let url = httpURL(path: "/api/config"),
              let (data, _) = try? await URLSession.shared.data(from: url),
              let config = try? JSONDecoder().decode(ConfigModel.self, from: data)
        else {
            // Ohne diese Angabe bleiben die Cues ausgeblendet, also dranbleiben
            guard isGated == nil, connectionState == .connected else { return }
            try? await Task.sleep(for: .seconds(3))
            return await loadConfig()
        }
        if MasterData.update(from: data) { masterData = .current }
        let positions = config.gewerkPositions ?? [:]
        if positions != gewerkPositions { gewerkPositions = positions }
        let gated = config.access?.gated ?? false
        if gated != isGated {
            isGated = gated
            UserDefaults.standard.set(gated, forKey: "serverGated")
            refreshViewer()
        }
    }

    func updateTriggeredChecklists(at time: Date = Date()) {
        guard let serverShow else { return }
        let due = ChecklistSchedule.dueIds(show: serverShow, currentCue: serverCue, time: time)
        if !due.isSubset(of: triggeredChecklistIds) { triggeredChecklistIds.formUnion(due) }
    }

    /// Erste fällige Aufgabenliste, die noch offene Punkte hat.
    var openChecklist: ChecklistModel? {
        activeShow?.checklists?.first { triggeredChecklistIds.contains($0.id) && !$0.isComplete && !$0.items.isEmpty }
    }

    private func handleShowReset() {
        triggeredChecklistIds = []
        Task { await reloadShow() }
    }

    func setChecklistItem(checklistId: String, itemId: String, checked: Bool) async {
        guard var show = serverShow,
              var checklists = show.checklists,
              let checklistIndex = checklists.firstIndex(where: { $0.id == checklistId }),
              let itemIndex = checklists[checklistIndex].items.firstIndex(where: { $0.id == itemId }),
              let url = httpURL(path: "/api/shows/\(show.id)/checklists/\(checklistId)")
        else { return }

        checklists[checklistIndex].items[itemIndex].checked = checked
        show.checklists = checklists
        serverShow = show
        applyFilter()

        do {
            var request = URLRequest(url: url)
            request.httpMethod = "PUT"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONEncoder().encode(checklists[checklistIndex])
            let (_, response) = try await URLSession.shared.data(for: request)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                await reloadShow()
                return
            }
        } catch {
            lastError = error.localizedDescription
            await reloadShow()
        }
    }

    func completeChecklist(_ checklistId: String) async {
        guard let checklist = activeShow?.checklists?.first(where: { $0.id == checklistId }) else { return }
        for item in checklist.items where !item.checked {
            await setChecklistItem(checklistId: checklistId, itemId: item.id, checked: true)
        }
    }

    private func httpURL(path: String) -> URL? {
        ServerAddress.httpURL(serverURL, path: path)
    }

    // MARK: - Display Timer (25 fps, main actor)

    private func startDisplayTimer() {
        displayTask?.cancel()
        displayTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                let interval: UInt64 = self?.isInBackground == true ? 500_000_000 : 40_000_000 // 2 bzw. 25 fps
                try? await Task.sleep(nanoseconds: interval)
                self?.applySnapshot()
            }
        }
    }

    /// Direkt nach dem Aufwachen ist das WLAN oft noch nicht bereit; der Verbindungsaufbau
    /// hängt dann ohne Fehlermeldung. Nach 5 s abbrechen und neu versuchen.
    private func startConnectTimeout(for socket: URLSessionWebSocketTask) {
        connectTimeoutTask?.cancel()
        connectTimeoutTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(5))
            guard !Task.isCancelled, let self, self.task === socket, self.connectionState == .connecting else { return }
            self.handleDisconnect(error: "Server antwortet nicht")
        }
    }

    private func startHeartbeat(for socket: URLSessionWebSocketTask) {
        heartbeatTask?.cancel()
        heartbeatTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(10))
                guard !Task.isCancelled, let self, self.task === socket else { return }
                socket.sendPing { [weak self] error in
                    guard let error else { return }
                    Task { @MainActor [weak self] in
                        guard let self, self.task === socket else { return }
                        self.handleDisconnect(error: error.localizedDescription)
                    }
                }
            }
        }
    }

    private func applySnapshot() {
        let s = snapshot.read()
        if s.tc != currentTc { currentTc = s.tc }
        if s.prev != previousCue { previousCue = s.prev }
        showCues(current: s.cur, next: s.next, tc: s.tc)
        if s.position != currentPosition { currentPosition = s.position }
    }

    // MARK: - Cue Events (main actor, immediate)

    private func handleCueFire(_ ev: CueFireEvent) {
        previousCue = ev.previousCue
        showCues(current: ev.cue, next: ev.nextCue, tc: ev.tc)
        // Kein Alarm für Cues anderer Gewerke
        guard viewer.sees(gewerk: ev.cue.gewerk, positions: ev.cue.positions) else { return }
        onCueFire?(ev.cue, nextCue)
    }

    func handleDisconnect(error: String? = nil) {
        guard connectionState != .disconnected || task != nil else { return }
        heartbeatTask?.cancel()
        displayTask?.cancel()
        receiveTask?.cancel()
        connectTimeoutTask?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        task = nil
        wsDelegate = nil
        lastError = error
        currentTc = "--:--:--:--"
        connectionState = .disconnected
        let delay = reconnectDelay
        reconnectDelay = min(reconnectDelay * 1.5, 30)
        reconnectTask = Task {
            try? await Task.sleep(for: .seconds(delay))
            guard !Task.isCancelled else { return }
            openSocket()
        }
    }

    // MARK: - Background Receive Loop (static, no main-actor capture)

    private static func receiveLoop(
        task: URLSessionWebSocketTask,
        snapshot: TCSnapshot,
        client: TCWSClient?
    ) async {
        let dec = JSONDecoder()
        do {
            while !Task.isCancelled {
                let msg = try await task.receive()
                if Task.isCancelled { break }

                guard case .string(let text) = msg,
                      let data = text.data(using: .utf8),
                      let sniff = try? dec.decode(WSTypeSniff.self, from: data)
                else { continue }

                switch sniff.type {
                case "TC_UPDATE":
                    guard let ev = try? dec.decode(TCUpdateEvent.self, from: data) else { continue }
                    // Write to snapshot — read by display timer on main actor
                    snapshot.update(tc: ev.tc, prev: ev.previousCue, cur: ev.currentCue, next: ev.nextCue, position: ev.currentPosition)

                case "CUE_FIRE":
                    guard let ev = try? dec.decode(CueFireEvent.self, from: data) else { continue }
                    // Cue events go to main actor immediately
                    await MainActor.run { client?.handleCueFire(ev) }

                case "CONFIG_CHANGED":
                    // Andere Show geladen (von Hand oder automatisch vom Tonstack)
                    // (nicht warten: Timecode muss weiter ankommen)
                    Task { await client?.reloadShow() }
                    Task { await client?.loadConfig() }

                case "SHOW_RESET":
                    await MainActor.run { client?.handleShowReset() }

                default: break
                }
            }
        } catch {
            guard !Task.isCancelled else { return }
            await MainActor.run { client?.handleDisconnect(error: error.localizedDescription) }
        }
    }
}

// MARK: - Thread-safe TC Snapshot

/// Written by the background receive task, read by the main-actor display timer.
final class TCSnapshot: @unchecked Sendable {
    private let lock = NSLock()
    private var _tc: String = "--:--:--:--"
    private var _prev: CueModel? = nil
    private var _cur: CueModel? = nil
    private var _next: CueModel? = nil
    private var _position: ShowPositionModel? = nil

    func update(tc: String, prev: CueModel?, cur: CueModel?, next: CueModel?, position: ShowPositionModel?) {
        lock.withLock {
            _tc = tc; _prev = prev; _cur = cur; _next = next; _position = position
        }
    }

    func read() -> (tc: String, prev: CueModel?, cur: CueModel?, next: CueModel?, position: ShowPositionModel?) {
        lock.withLock { (_tc, _prev, _cur, _next, _position) }
    }
}

// MARK: - WebSocket Handshake Delegate

private final class WSOpenDelegate: NSObject, URLSessionWebSocketDelegate {
    private let onOpen: () -> Void
    init(onOpen: @escaping () -> Void) { self.onOpen = onOpen }
    func urlSession(_ session: URLSession,
                    webSocketTask: URLSessionWebSocketTask,
                    didOpenWithProtocol protocol: String?) { onOpen() }
}
