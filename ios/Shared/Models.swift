import Foundation
import SwiftUI

// MARK: - Server Models

struct CueModel: Codable, Identifiable, Equatable {
    let id: String
    let tc: String
    let title: String
    let message: String
    let color: String       // hex "#rrggbb"
    var gewerk: String?     // nil = für alle
    var positions: [String]? // leer = ganzes Gewerk

    var swiftUIColor: Color {
        Color(hex: color) ?? .accentColor
    }
}

struct ShowPositionModel: Codable, Identifiable, Equatable {
    let id: String
    let name: String
    let startTc: String
    let endTc: String
}

struct ChecklistTriggerModel: Codable, Equatable {
    let type: String
    let cueId: String?
    let time: String?
}

struct ChecklistItemModel: Codable, Identifiable, Equatable {
    let id: String
    let text: String
    var checked: Bool
}

struct ChecklistModel: Codable, Identifiable, Equatable {
    let id: String
    let title: String
    let trigger: ChecklistTriggerModel
    var items: [ChecklistItemModel]
    var gewerk: String?
    var positions: [String]?

    var isComplete: Bool {
        !items.isEmpty && items.allSatisfy(\.checked)
    }
}

struct ShowModel: Codable, Identifiable, Equatable {
    let id: String
    let name: String
    var cues: [CueModel]
    let positions: [ShowPositionModel]
    var checklists: [ChecklistModel]?
}

/// Ausschnitt aus GET /api/config
struct ConfigModel: Codable {
    struct AccessState: Codable {
        let gated: Bool?
    }

    let gewerkPositions: [String: [String]]?
    let access: AccessState?
}

struct TCUpdateEvent: Codable {
    let type: String
    let tc: String
    let previousCue: CueModel?
    let currentCue: CueModel?
    let nextCue: CueModel?
    let currentPosition: ShowPositionModel?
}

struct CueFireEvent: Codable {
    let type: String
    let tc: String
    let cue: CueModel
    let previousCue: CueModel?
    let nextCue: CueModel?
}

extension Notification.Name {
    /// Eine Aufgabe wurde über die Live Activity abgehakt.
    static let checklistChangedOutsideApp = Notification.Name("checklistChangedOutsideApp")
    /// „Beenden“ im Banner getippt.
    static let stopListeningRequested = Notification.Name("stopListeningRequested")
}

struct WSTypeSniff: Codable {
    let type: String
}

// MARK: - Connection State

enum ConnectionState: Equatable {
    case disconnected
    case connecting
    case connected
}

// MARK: - Color Helper

extension Color {
    init?(hex: String) {
        var h = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        if h.hasPrefix("#") { h = String(h.dropFirst()) }
        guard h.count == 6, let val = UInt64(h, radix: 16) else { return nil }
        let r = Double((val >> 16) & 0xFF) / 255
        let g = Double((val >> 8)  & 0xFF) / 255
        let b = Double( val        & 0xFF) / 255
        self.init(red: r, green: g, blue: b)
    }
}
