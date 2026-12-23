import ActivityKit
import AppIntents
import Foundation

/// „Beenden“ im Banner. Läuft wie `CompleteTaskIntent` im Prozess der App, auch wenn sie
/// nicht mehr lief: Dann räumt es ein stehen gebliebenes Banner weg.
struct StopListeningIntent: LiveActivityIntent {
    static var title: LocalizedStringResource { "Mithören beenden" }
    static var isDiscoverable: Bool { false }

    func perform() async throws -> some IntentResult {
        // Zuerst die App, sonst könnte sie gleich ein neues Banner starten
        await MainActor.run {
            NotificationCenter.default.post(name: .stopListeningRequested, object: nil)
        }
        for activity in Activity<TCCueActivityAttributes>.activities {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
        return .result()
    }
}
