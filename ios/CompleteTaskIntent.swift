import ActivityKit
import AppIntents
import Foundation

/// Hakt einen Punkt direkt im Sperrbildschirm oder in der Dynamic Island ab.
///
/// Als `LiveActivityIntent` läuft `perform()` im Prozess der App, auch wenn sie
/// angehalten war. Deshalb darf es das Banner selbst aktualisieren.
struct CompleteTaskIntent: LiveActivityIntent {
    static var title: LocalizedStringResource { "Aufgabe abhaken" }
    static var isDiscoverable: Bool { false }

    @Parameter(title: "Show") var showId: String
    @Parameter(title: "Liste") var checklistId: String
    @Parameter(title: "Punkt") var itemId: String

    init() {}

    init(task: TCCueActivityAttributes.PendingTask) {
        showId = task.showId
        checklistId = task.checklistId
        itemId = task.itemId
    }

    func perform() async throws -> some IntentResult {
        do {
            let checklist = try await ChecklistAPI.check(showId: showId, checklistId: checklistId, itemId: itemId)
            await updateBanner { _ in .init(showId: showId, checklist: checklist) }
            await MainActor.run {
                NotificationCenter.default.post(name: .checklistChangedOutsideApp, object: nil)
            }
        } catch {
            await updateBanner { task in
                var task = task
                task?.failed = true
                return task
            }
        }
        return .result()
    }

    private func updateBanner(
        _ change: (TCCueActivityAttributes.PendingTask?) -> TCCueActivityAttributes.PendingTask?
    ) async {
        for activity in Activity<TCCueActivityAttributes>.activities
        where activity.content.state.task?.checklistId == checklistId {
            var state = activity.content.state
            state.task = change(state.task)
            // staleDate unverändert lassen: Cue und Timecode sind dadurch nicht aktueller geworden.
            await activity.update(ActivityContent(state: state, staleDate: activity.content.staleDate))
        }
    }
}
