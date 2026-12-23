import ActivityKit
import Foundation
import os
import UIKit

@MainActor
final class LiveActivityManager: ObservableObject {
    static let shared = LiveActivityManager()

    /// Warum beim Mithören kein Banner da ist. `nil` = alles in Ordnung.
    @Published private(set) var problem: String?

    /// Banner vom Nutzer weggewischt oder von iOS beendet.
    var onEndedOutsideApp: (() -> Void)?

    private let log = Logger(subsystem: "com.tccue.ios", category: "LiveActivity")

    private var activity: Activity<TCCueActivityAttributes>?
    private var stateObserver: Task<Void, Never>?
    private var pendingState: TCCueActivityAttributes.ContentState?
    private var isUpdating = false

    private var previousSample: (seconds: TimeInterval, date: Date)?
    private var stableAnchorDate: Date?
    private var lastAnchorSyncDate = Date.distantPast
    private var lastPublishedState: TCCueActivityAttributes.ContentState?

    /// Spätestens dann erneuern, damit das Banner nicht als veraltet gilt.
    private static let refreshInterval: TimeInterval = 30

    /// Beendete Banner bleiben noch eine Weile in `activities` stehen. Ohne diesen Filter
    /// würden sie weiter aktualisiert und nach Aus/Ein erschiene kein neues Banner.
    private var liveActivities: [Activity<TCCueActivityAttributes>] {
        Activity<TCCueActivityAttributes>.activities.filter {
            $0.activityState != .ended && $0.activityState != .dismissed
        }
    }

    func reconcile(with client: TCWSClient, enabled: Bool) {
        let cue = client.currentCue
        let nextCue = client.nextCue
        let currentTc = client.currentTc
        guard enabled else {
            end()
            return
        }

        ensureSingleActivity()
        guard activity != nil else { return }

        let now = Date()
        let seconds = tcSeconds(currentTc)
        let isRunning = detectRunning(seconds: seconds, now: now)
        let anchorChanged = updateAnchor(seconds: seconds, now: now, isRunning: isRunning)

        let state = TCCueActivityAttributes.ContentState(
            currentCueTitle: cue?.title ?? "Kein Cue",
            currentCueColor: cue?.color ?? "#888888",
            currentTc: currentTc,
            tcAnchorDate: isRunning ? stableAnchorDate : nil,
            isTcRunning: isRunning,
            currentCueTc: cue?.tc,
            nextCueTitle: nextCue?.title,
            nextCueTc: nextCue?.tc,
            receivedAt: now,
            task: client.activeShow.flatMap { show in
                client.openChecklist.flatMap { .init(showId: show.id, checklist: $0) }
            }
        )

        guard shouldPublish(state, anchorChanged: anchorChanged) else { return }
        enqueue(state)
    }

    /// Beim Beenden der App: iOS lässt nur diesen einen Aufruf Zeit, deshalb blockierend.
    nonisolated static func endAllBlocking() {
        let done = DispatchSemaphore(value: 0)
        Task.detached {
            for activity in Activity<TCCueActivityAttributes>.activities {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
            done.signal()
        }
        _ = done.wait(timeout: .now() + 2)
    }

    /// Beendet auch Banner, die von einem früheren Lauf der App übrig sind.
    func end() {
        report(nil)
        stateObserver?.cancel()
        stateObserver = nil
        pendingState = nil
        lastPublishedState = nil
        stableAnchorDate = nil
        previousSample = nil

        let activities = liveActivities
        activity = nil
        Task {
            for activity in activities {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
        }
    }

    private func report(_ message: String?) {
        guard problem != message else { return }
        problem = message
        if let message { log.error("\(message, privacy: .public)") }
    }

    private func ensureSingleActivity() {
        // Fremde Banner nicht übernehmen: Das könnte eines sein, das gerade beendet wird.
        let activities = liveActivities
        let others = activities.filter { $0.id != activity?.id }
        if !others.isEmpty {
            Task {
                for other in others { await other.end(nil, dismissalPolicy: .immediate) }
            }
        }
        if activity != nil, others.count < activities.count { return }

        let authorization = ActivityAuthorizationInfo()
        guard authorization.areActivitiesEnabled else {
            report("In den iOS-Einstellungen für QLyst sind Live-Aktivitäten ausgeschaltet.")
            return
        }

        // iOS erlaubt den Start nur im Vordergrund, Updates auch danach.
        guard UIApplication.shared.applicationState == .active else { return }

        let state = placeholderState
        do {
            let newActivity = try Activity.request(
                attributes: TCCueActivityAttributes(),
                content: activityContent(for: state),
                pushType: nil
            )
            activity = newActivity
            lastPublishedState = state
            observe(newActivity)
            report(nil)
            log.notice("Banner gestartet")
        } catch {
            report("Banner konnte nicht starten: \(error.localizedDescription)")
        }
    }

    private func observe(_ observedActivity: Activity<TCCueActivityAttributes>) {
        stateObserver?.cancel()
        stateObserver = Task { [weak self] in
            for await state in observedActivity.activityStateUpdates {
                guard !Task.isCancelled else { return }
                if state == .dismissed || state == .ended {
                    await MainActor.run {
                        guard self?.activity?.id == observedActivity.id else { return }
                        self?.activity = nil
                        self?.lastPublishedState = nil
                        self?.onEndedOutsideApp?()
                    }
                    return
                }
            }
        }
    }

    private func detectRunning(seconds: TimeInterval?, now: Date) -> Bool {
        defer {
            if let seconds {
                previousSample = (seconds, now)
            } else {
                previousSample = nil
            }
        }
        guard let seconds, let previousSample else { return false }
        let elapsed = now.timeIntervalSince(previousSample.date)
        let advanced = seconds - previousSample.seconds
        return elapsed < 3 && advanced > 0.1 && advanced < elapsed + 2
    }

    private func updateAnchor(seconds: TimeInterval?, now: Date, isRunning: Bool) -> Bool {
        guard isRunning, let seconds else {
            let changed = stableAnchorDate != nil
            stableAnchorDate = nil
            return changed
        }

        let proposed = now.addingTimeInterval(-seconds)
        guard let anchor = stableAnchorDate else {
            stableAnchorDate = proposed
            lastAnchorSyncDate = now
            return true
        }

        let drift = abs(now.timeIntervalSince(anchor) - seconds)
        if drift > 1.25 || now.timeIntervalSince(lastAnchorSyncDate) > 30 {
            stableAnchorDate = proposed
            lastAnchorSyncDate = now
            return true
        }
        return false
    }

    private func shouldPublish(
        _ state: TCCueActivityAttributes.ContentState,
        anchorChanged: Bool
    ) -> Bool {
        guard let previous = lastPublishedState else { return true }
        if anchorChanged || state.isTcRunning != previous.isTcRunning { return true }
        if state.task != previous.task { return true }
        if state.receivedAt.timeIntervalSince(previous.receivedAt) > Self.refreshInterval { return true }
        if state.currentCueTitle != previous.currentCueTitle ||
            state.currentCueColor != previous.currentCueColor ||
            state.currentCueTc != previous.currentCueTc ||
            state.nextCueTitle != previous.nextCueTitle ||
            state.nextCueTc != previous.nextCueTc {
            return true
        }
        return !state.isTcRunning && state.currentTc != previous.currentTc
    }

    private func enqueue(_ state: TCCueActivityAttributes.ContentState) {
        pendingState = state
        guard !isUpdating else { return }
        isUpdating = true

        Task { [weak self] in
            while let self, let next = self.pendingState {
                self.pendingState = nil
                guard let activity = self.activity else { break }
                await activity.update(self.activityContent(for: next))
                self.lastPublishedState = next
            }
            self?.isUpdating = false
        }
    }

    private var placeholderState: TCCueActivityAttributes.ContentState {
        TCCueActivityAttributes.ContentState(
            currentCueTitle: "Verbunden",
            currentCueColor: "#888888",
            currentTc: "--:--:--:--",
            tcAnchorDate: nil,
            isTcRunning: false,
            currentCueTc: nil,
            nextCueTitle: nil,
            nextCueTc: nil,
            receivedAt: Date(),
            task: nil
        )
    }

    private func activityContent(
        for state: TCCueActivityAttributes.ContentState
    ) -> ActivityContent<TCCueActivityAttributes.ContentState> {
        ActivityContent(state: state, staleDate: Date().addingTimeInterval(TCCueActivityAttributes.staleAfter))
    }

    private func tcSeconds(_ tc: String) -> TimeInterval? {
        let parts = tc.split(separator: ":").compactMap { Double($0) }
        guard parts.count == 4 else { return nil }
        return parts[0] * 3600 + parts[1] * 60 + parts[2] + parts[3] / 25
    }
}
