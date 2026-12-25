import Foundation

/// Kommt vom Server (server/src/masterData.ts). Die Positionen gelten, solange dort keine
/// eigene Liste gepflegt ist.
struct Gewerk: Codable, Identifiable, Equatable {
    let id: String
    let label: String
    let positions: [String]

    /// Zuletzt vom Server gemeldet.
    static var all: [Gewerk] { MasterData.current.gewerke }

    /// Nur bis zur ersten Verbindung und für ältere Server. Änderungen gehören in den Server.
    static let builtIn = [
        Gewerk(id: "licht", label: "Licht", positions: ["Stellwerk", "Verfolger 1", "Verfolger 2"]),
        Gewerk(id: "ton", label: "Ton", positions: ["Monitor", "FOH", "Radioraum"]),
        Gewerk(id: "buehne", label: "Bühne", positions: ["Bühnenmeister", "Seite Links", "Seite Rechts", "Schnürboden"]),
        Gewerk(id: "regie", label: "Regie", positions: ["Inspizient", "Regie-Pult"]),
        Gewerk(id: "video", label: "Video", positions: ["Projektion"]),
    ]
}

/// Anmeldung per Passwort. Geprüft wird es vom Server (POST /api/config/login), hier
/// steht nur das Ergebnis, nie das Passwort.
struct Access: Codable, Equatable {
    enum Level: String, Codable {
        case admin, meister, position
    }

    var level: Level
    var gewerk: String?

    private static let key = "access"

    static var stored: Access? {
        get { UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(Access.self, from: $0) } }
        set { UserDefaults.standard.set(newValue.flatMap { try? JSONEncoder().encode($0) }, forKey: key) }
    }

    var label: String {
        let name = Gewerk.all.first { $0.id == gewerk }?.label ?? gewerk ?? ""
        switch level {
        case .admin: return "Admin"
        case .meister: return "\(name) · Meister"
        case .position: return name
        }
    }

    /// Schränkt die Auswahl auf das ein, was das Passwort freigibt: Admin alles, Meister
    /// das eigene Gewerk, Position nur eine einzelne Position darin.
    func limit(_ choice: Viewer) -> Viewer {
        guard level != .admin, let gewerk else { return choice }
        let position = choice.gewerk == gewerk ? choice.position : ""
        return Viewer(gewerk: gewerk, position: position, blocked: level == .position && position.isEmpty)
    }
}

/// Wessen Cues und Aufgaben dieses Gerät zeigt. Ohne Gewerk alles.
struct Viewer: Equatable {
    static let gewerkKey = "viewerGewerk"
    static let positionKey = "viewerPosition"

    var gewerk = ""
    /// Leer = alle Positionen des Gewerks (wie „Meister" in der Web-App).
    var position = ""
    /// Anmeldung fehlt noch: nichts zeigen.
    var blocked = false

    static var stored: Viewer {
        let defaults = UserDefaults.standard
        return Viewer(gewerk: defaults.string(forKey: gewerkKey) ?? "",
                      position: defaults.string(forKey: positionKey) ?? "")
    }

    var showsEverything: Bool { gewerk.isEmpty && !blocked }

    func store() {
        UserDefaults.standard.set(gewerk, forKey: Self.gewerkKey)
        UserDefaults.standard.set(position, forKey: Self.positionKey)
    }

    var label: String? {
        guard !gewerk.isEmpty else { return nil }
        let name = Gewerk.all.first { $0.id == gewerk }?.label ?? gewerk
        return position.isEmpty ? name : "\(name) · \(position)"
    }

    /// Gleiche Regeln wie `cueVisibleToIdentity` in der Web-App.
    func sees(gewerk itemGewerk: String?, positions: [String]?) -> Bool {
        if blocked { return false }
        if showsEverything { return true }
        guard let itemGewerk, !itemGewerk.isEmpty else { return true } // allgemein: für alle
        guard itemGewerk == gewerk else { return false }
        guard !position.isEmpty, let positions, !positions.isEmpty else { return true }
        return positions.contains(position)
    }

    func filter(_ show: ShowModel) -> ShowModel {
        var show = show
        show.cues = show.cues.filter { sees(gewerk: $0.gewerk, positions: $0.positions) }
        show.checklists = show.checklists?.filter { sees(gewerk: $0.gewerk, positions: $0.positions) }
        return show
    }

    /// Aktueller und nächster Cue innerhalb der sichtbaren Cues. Der Server meldet den
    /// aktuellen Cue über alle Gewerke hinweg, der hier vielleicht gar nicht zu sehen ist.
    /// TCs sind zweistellig aufgefüllt, der Textvergleich gilt für jede Framerate.
    static func around(_ tc: String, in cues: [CueModel]) -> (current: CueModel?, next: CueModel?) {
        let sorted = cues.sorted { $0.tc < $1.tc }
        guard tc.first?.isNumber == true else { return (nil, sorted.first) }
        return (sorted.last { $0.tc <= tc }, sorted.first { $0.tc > tc })
    }
}
