import Foundation

/// Mac Catalyst kennt keine Live Activities.
@MainActor
final class LiveActivityManager: ObservableObject {
    static let shared = LiveActivityManager()
    @Published private(set) var problem: String?

    var onEndedOutsideApp: (() -> Void)?

    nonisolated static func endAllBlocking() {}
    func reconcile(with client: TCWSClient, enabled: Bool) {}
}
