import SwiftUI

struct ContentView: View {
    @EnvironmentObject private var client: TCWSClient
    @State private var selection = 0

    var body: some View {
        TabView(selection: $selection) {
            Group {
                if client.needsLogin {
                    LoginView(client: client, access: client.access, positions: client.positions(for: client.access?.gewerk))
                } else {
                    LiveView()
                }
            }
                .tag(0)
                .tabItem {
                    Label("Live", systemImage: "dot.radiowaves.left.and.right")
                }

            SettingsView()
                .tag(1)
                .tabItem {
                    Label("Einstellungen", systemImage: "gearshape")
                }
        }
        .tint(.orange)
        .font(.custom("Lexend", size: 17, relativeTo: .body))
        .onOpenURL { url in
            // qlyst://live bzw. qlyst://live/<Aufgabenliste> (Tipp auf die Live Activity)
            guard url.scheme == "qlyst", url.host() == "live" else { return }
            selection = 0
            client.focusRequest = url.pathComponents.count > 1 ? url.lastPathComponent : ""
        }
    }
}
