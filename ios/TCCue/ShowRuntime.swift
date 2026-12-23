import Combine
import Foundation

/// Treibt Live Activity und Hintergrundbetrieb an, unabhängig von der Oberfläche:
/// SwiftUI wertet Ansichten bei gesperrtem Handy nicht verlässlich aus.
@MainActor
final class ShowRuntime: ObservableObject {
    let keeper = BackgroundKeeper()

    private let client: TCWSClient
    private var loop: Task<Void, Never>?
    private var checklistObserver: AnyCancellable?
    private var lastTick = Date()
    private var lastTc = ""
    private var movingTicks = 0
    private var isInBackground = false

    init(client: TCWSClient) {
        self.client = client
    }

    func start() {
        guard loop == nil else { return }
        client.onCueFire = { [weak self] cue, _ in self?.cueFired(cue) }
        checklistObserver = NotificationCenter.default
            .publisher(for: .checklistChangedOutsideApp)
            .sink { [weak self] _ in
                guard let client = self?.client else { return }
                Task { await client.reloadShow() }
            }
        connect()
        lastTick = Date()
        loop = Task { [weak self] in
            while !Task.isCancelled {
                self?.tick()
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    func setInBackground(_ value: Bool) {
        isInBackground = value
        client.isInBackground = value
        if !value { HapticManager.clearNotification() }
        tick()
    }

    func connect() {
        let server = ServerAddress.stored
        guard !server.isEmpty else { return }
        client.connect(serverURL: server)
    }

    func refreshBanner() {
        let enabled = Self.flag("liveActivityEnabled", default: true) && !client.needsLogin
        LiveActivityManager.shared.reconcile(with: client, enabled: enabled)
    }

    private func tick() {
        let now = Date()
        // Lücke im Takt: iOS hatte die App angehalten, die Verbindung ist vermutlich tot.
        if now.timeIntervalSince(lastTick) > 5 { client.reconnectAfterBackground() }

        // Erst nach zwei Schritten in Folge zählen: Beim Verbinden springt der Wert einmal.
        let moved = client.connectionState == .connected && client.currentTc != lastTc
        if now.timeIntervalSince(lastTick) > 0.5 {
            movingTicks = moved ? movingTicks + 1 : 0
            lastTc = client.currentTc
            lastTick = now
        }

        client.refreshViewer()
        client.updateTriggeredChecklists(at: now)
        keeper.update(timecodeRunning: movingTicks >= 2, now: now)
        refreshBanner()
    }

    private func cueFired(_ cue: CueModel) {
        if isInBackground {
            if Self.flag("cueAlertEnabled", default: false) {
                HapticManager.notify(cue)
                HapticManager.alarm()
            }
            refreshBanner()
        } else if Self.flag("hapticsEnabled", default: true) {
            HapticManager.alarm()
        }
    }

    private static func flag(_ key: String, default value: Bool) -> Bool {
        UserDefaults.standard.object(forKey: key) as? Bool ?? value
    }
}
