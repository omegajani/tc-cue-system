import ActivityKit
import Foundation

struct TCCueActivityAttributes: ActivityAttributes {
    /// Kommt so lange kein Update, gilt die Anzeige als veraltet. Solange die App läuft,
    /// erneuert sie früher.
    static let staleAfter: TimeInterval = 45

    struct ContentState: Codable, Hashable {
        var currentCueTitle: String
        var currentCueColor: String   // hex "#rrggbb"
        var currentTc: String
        var tcAnchorDate: Date?
        var isTcRunning: Bool
        var currentCueTc: String?
        var nextCueTitle: String?
        var nextCueTc: String?
        /// Wann `currentTc` empfangen wurde. Wird angezeigt, sobald keine Updates mehr kommen.
        var receivedAt: Date
        /// Fällige Aufgabenliste mit dem nächsten offenen Punkt.
        var task: PendingTask?
    }

    struct PendingTask: Codable, Hashable {
        var showId: String
        var checklistId: String
        var checklistTitle: String
        var itemId: String
        var itemText: String
        var openCount: Int
        /// Letztes Abhaken hat den Server nicht erreicht.
        var failed = false
    }
}

extension TCCueActivityAttributes.PendingTask {
    /// Nächster offener Punkt einer Liste, `nil` wenn alles erledigt ist.
    init?(showId: String, checklist: ChecklistModel) {
        let open = checklist.items.filter { !$0.checked }
        guard let item = open.first else { return nil }
        self.init(
            showId: showId,
            checklistId: checklist.id,
            checklistTitle: String(checklist.title.prefix(80)),
            itemId: item.id,
            itemText: String(item.text.prefix(160)),
            openCount: open.count
        )
    }
}
