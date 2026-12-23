import Foundation

/// Mac Catalyst kennt keine Live Activities.
@MainActor
final class LiveActivityManager: ObservableObject {
    static let shared = LiveActivityManager()
    @Published private(set) var problem: String?

    func reconcile(with client: TCWSClient, enabled: Bool) {}
}
