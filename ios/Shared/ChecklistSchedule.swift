import Foundation

/// Welche Aufgabenlisten sind gerade fällig? Gleiche Regeln wie in der Web-App
/// (renderLiveChecklists).
enum ChecklistSchedule {
    static func dueIds(show: ShowModel, currentCue: CueModel?, time: Date) -> Set<String> {
        let cues = show.cues.sorted { seconds($0.tc) < seconds($1.tc) }
        let now = timeFormatter.string(from: time)

        return Set((show.checklists ?? []).filter { checklist in
            switch checklist.trigger.type {
            case "before-first-cue":
                return currentCue == nil || currentCue?.id == cues.first?.id
            case "after-cue":
                guard let currentCue,
                      let triggerCue = cues.first(where: { $0.id == checklist.trigger.cueId })
                else { return false }
                return seconds(currentCue.tc) >= seconds(triggerCue.tc)
            case "time":
                return now >= (checklist.trigger.time ?? "99:99")
            default:
                return false
            }
        }.map(\.id))
    }

    private static func seconds(_ tc: String) -> Double {
        let parts = tc.split(separator: ":").compactMap { Double($0) }
        guard parts.count == 4 else { return 0 }
        return parts[0] * 3600 + parts[1] * 60 + parts[2] + parts[3] / 25
    }

    private static let timeFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "HH:mm"
        return formatter
    }()
}
