import Foundation

/// Wann das Mithören von selbst endet. Beendet wird es sonst nur vom Nutzer.
enum ListeningRule {
    /// Letzter eigener Cue durch, Timecode steht, nichts mehr zu erledigen.
    static let afterLastCue: TimeInterval = 5 * 60
    /// Timecode steht, es kommt aber noch etwas: Pause.
    static let pause: TimeInterval = 45 * 60
    /// Seit dem Start noch kein Timecode.
    static let waiting: TimeInterval = 2 * 3600
    /// Danach ist immer Schluss, auch wenn der Timecode weiterläuft.
    static let maximum: TimeInterval = 4 * 3600

    static func endsAt(startedAt: Date, lastTimecodeAt: Date?, lastCueDone: Bool, hasOpenTask: Bool) -> Date {
        let limit = startedAt.addingTimeInterval(maximum)
        guard let lastTimecodeAt else { return min(limit, startedAt.addingTimeInterval(waiting)) }
        let rest = lastCueDone && !hasOpenTask ? afterLastCue : pause
        return min(limit, lastTimecodeAt.addingTimeInterval(rest))
    }
}
