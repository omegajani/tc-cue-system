import AudioToolbox
import UIKit
import UserNotifications

/// Alarm bei einem Cue. Der Alarm der Live Activity lässt nur den Bildschirm aufleuchten
/// und ist in der Tasche nicht zu merken.
@MainActor
enum HapticManager {
    private static var vibration: Task<Void, Never>?

    /// Drei kräftige Vibrationen, auch bei gesperrtem Handy, solange der Hintergrundbetrieb läuft.
    static func alarm() {
        vibration?.cancel()
        vibration = Task {
            for _ in 0..<3 {
#if !targetEnvironment(macCatalyst)
                AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
#endif
                try? await Task.sleep(for: .milliseconds(700))
                if Task.isCancelled { return }
            }
        }
    }

    // MARK: - Mitteilung (gesperrtes Handy, Apple Watch)

    static func requestPermission() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
    }

    /// Mitteilung mit Ton bzw. Vibration bei stummem Handy. Ersetzt die des vorigen Cues,
    /// damit sich während der Show nichts ansammelt.
    static func notify(_ cue: CueModel) {
        let content = UNMutableNotificationContent()
        content.title = cue.title
        content.body = cue.message
        content.sound = .default
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: "cue", content: content, trigger: nil)
        )
    }

    /// Mithören ist von selbst zu Ende gegangen, obwohl noch Cues kommen.
    static func notifyStopped() {
        let content = UNMutableNotificationContent()
        content.title = "QLyst hört nicht mehr mit"
        content.body = "Geht es noch weiter? Dann App öffnen und Mithören neu starten."
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: "stopped", content: content, trigger: nil)
        )
    }

    static func clearNotification() {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["cue", "stopped"])
    }
}
