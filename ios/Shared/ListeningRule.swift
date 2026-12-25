import Foundation

/// Zeiten in Sekunden. Vorgaben nur bis zur ersten Verbindung und für ältere Server,
/// Änderungen gehören in den Server (server/src/masterData.ts).
struct ListeningTimes: Codable, Equatable {
    /// Letzter eigener Cue durch, Timecode steht, nichts mehr zu erledigen.
    var afterLastCue: TimeInterval = 5 * 60
    /// Timecode steht, es kommt aber noch etwas: Pause.
    var pause: TimeInterval = 45 * 60
    /// Seit dem Start noch kein Timecode.
    var waiting: TimeInterval = 2 * 3600
    /// Danach ist immer Schluss, auch wenn der Timecode weiterläuft.
    var maximum: TimeInterval = 4 * 3600

    var isValid: Bool { [afterLastCue, pause, waiting, maximum].allSatisfy { $0 > 0 } }
}

/// Wann das Mithören von selbst endet. Beendet wird es sonst nur vom Nutzer.
enum ListeningRule {
    static func endsAt(startedAt: Date, lastTimecodeAt: Date?, lastCueDone: Bool, hasOpenTask: Bool) -> Date {
        let times = MasterData.current.listening
        let limit = startedAt.addingTimeInterval(times.maximum)
        guard let lastTimecodeAt else { return min(limit, startedAt.addingTimeInterval(times.waiting)) }
        let rest = lastCueDone && !hasOpenTask ? times.afterLastCue : times.pause
        return min(limit, lastTimecodeAt.addingTimeInterval(rest))
    }

    /// „5 Minuten", „4 Stunden"
    static func label(_ seconds: TimeInterval) -> String {
        let minutes = Int((seconds / 60).rounded(.up))
        if minutes >= 120, minutes % 60 == 0 { return "\(minutes / 60) Stunden" }
        return minutes == 1 ? "1 Minute" : "\(minutes) Minuten"
    }
}
