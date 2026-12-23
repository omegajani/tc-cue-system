import Combine
import Foundation
import UIKit

/// Banner und Hintergrundbetrieb laufen genau dann, wenn der Nutzer mithört.
/// Treibt beides an, unabhängig von der Oberfläche:
/// SwiftUI wertet Ansichten bei gesperrtem Handy nicht verlässlich aus.
@MainActor
final class ShowRuntime: ObservableObject {
    let keeper = BackgroundKeeper()

    private let client: TCWSClient
    private var loop: Task<Void, Never>?
    private var observers: Set<AnyCancellable> = []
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
        LiveActivityManager.shared.onEndedOutsideApp = { [weak self] in self?.stopListening() }
        NotificationCenter.default
            .publisher(for: .stopListeningRequested)
            .sink { [weak self] _ in self?.stopListening() }
            .store(in: &observers)
        // App im App-Umschalter weggewischt: Banner noch schnell wegräumen
        NotificationCenter.default
            .publisher(for: UIApplication.willTerminateNotification)
            .sink { _ in LiveActivityManager.endAllBlocking() }
            .store(in: &observers)
        NotificationCenter.default
            .publisher(for: .checklistChangedOutsideApp)
            .sink { [weak self] _ in
                guard let client = self?.client else { return }
                Task { await client.reloadShow() }
            }
            .store(in: &observers)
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
        LiveActivityManager.shared.reconcile(with: client, enabled: keeper.isListening)
    }

    func startListening() {
        keeper.start()
        tick()
    }

    /// Einziger Weg zum Beenden: Knopf in der App, Banner, Abmelden oder abgelaufene Zeit.
    func stopListening() {
        keeper.stop()
        refreshBanner()
    }

    private func tick() {
        let now = Date()
        // Lücke im Takt: iOS hatte die App angehalten, die Verbindung ist vermutlich tot.
        if now.timeIntervalSince(lastTick) > 5 { client.reconnectAfterBackground() }

        // Erst nach zwei Schritten vorwärts zählen: Beim Verbinden springt der Wert einmal,
        // und Zurückspulen nach der Show ist kein laufender Timecode.
        let moved = client.connectionState == .connected && client.currentTc > lastTc
        if now.timeIntervalSince(lastTick) > 0.5 {
            movingTicks = moved ? movingTicks + 1 : 0
            lastTc = client.currentTc
            lastTick = now
        }

        client.refreshViewer()
        client.updateTriggeredChecklists(at: now)
        if client.needsLogin { keeper.stop() }

        let lastCueDone = client.currentCue != nil && client.nextCue == nil
        let goesOn = keeper.update(
            timecodeRunning: movingTicks >= 2, lastCueDone: lastCueDone,
            hasOpenTask: client.openChecklist != nil, now: now
        )
        if !goesOn {
            keeper.stop()
            if !keeper.showFinished { HapticManager.notifyStopped() }
        }
        refreshBanner()
    }

    private func cueFired(_ cue: CueModel) {
        if isInBackground {
            guard keeper.isListening else { return }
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
