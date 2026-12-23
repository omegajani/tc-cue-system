import SwiftUI

@main
struct TCCueApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var client: TCWSClient
    @StateObject private var runtime: ShowRuntime
    @AppStorage("liveActivityEnabled") private var liveActivityEnabled = true

    init() {
        let client = TCWSClient()
        _client = StateObject(wrappedValue: client)
        _runtime = StateObject(wrappedValue: ShowRuntime(client: client))
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(client)
                .environmentObject(runtime.keeper)
                .preferredColorScheme(.dark)
                .onAppear { runtime.start() }
                .onChange(of: client.connectionState) { _, _ in runtime.refreshBanner() }
                .onChange(of: liveActivityEnabled) { _, _ in runtime.refreshBanner() }
                .onChange(of: scenePhase) { _, phase in
                    switch phase {
                    case .background:
                        runtime.setInBackground(true)
                    case .active:
                        runtime.setInBackground(false)
                        runtime.connect()
                    default:
                        break
                    }
                }
        }
    }
}
