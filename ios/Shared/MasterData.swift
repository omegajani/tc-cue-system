import Foundation

/// Stammdaten vom Server (GET /api/config). Die letzten Werte bleiben gespeichert, damit sie
/// auch ohne Verbindung gelten.
struct MasterData: Codable, Equatable {
    var gewerke = Gewerk.builtIn
    var listening = ListeningTimes()

    private static let key = "masterData"

    private(set) static var current: MasterData =
        UserDefaults.standard.data(forKey: key)
            .flatMap { try? JSONDecoder().decode(MasterData.self, from: $0) } ?? MasterData()

    /// Übernimmt, was brauchbar ist; ältere Server melden nichts davon. `true` bei Änderung.
    static func update(from config: Data) -> Bool {
        struct Gewerke: Decodable { let gewerke: [Gewerk] }
        struct Listening: Decodable { let listening: ListeningTimes }

        var next = current
        let decoder = JSONDecoder()
        if let gewerke = try? decoder.decode(Gewerke.self, from: config).gewerke, !gewerke.isEmpty {
            next.gewerke = gewerke
        }
        if let times = try? decoder.decode(Listening.self, from: config).listening, times.isValid {
            next.listening = times
        }
        guard next != current else { return false }
        current = next
        UserDefaults.standard.set(try? JSONEncoder().encode(next), forKey: key)
        return true
    }
}
