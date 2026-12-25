import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var client: TCWSClient
    @EnvironmentObject private var runtime: ShowRuntime
    @AppStorage("serverURL") private var serverURL = TCWSClient.defaultServerURL
    @AppStorage("hapticsEnabled") private var hapticsEnabled = true
    @AppStorage("screenFlashEnabled") private var screenFlashEnabled = true
    @AppStorage("cueAlertEnabled") private var cueAlertEnabled = false

    @StateObject private var discovery = BonjourDiscovery()
    @State private var testResult: TestResult?
    @State private var isTesting = false
    @State private var notificationsDenied = false

    var body: some View {
        NavigationStack {
            Form {
                connectionSection

                if !discovery.servers.isEmpty {
                    discoveredServersSection
                }

                ViewerSection(
                    client: client,
                    access: client.access,
                    isGated: client.isGated == true,
                    serverPositions: client.gewerkPositions,
                    gewerke: client.masterData.gewerke
                )
                feedbackSection
                listeningSection
                statusSection
            }
            .navigationTitle("Einstellungen")
            .onAppear {
                discovery.start()
            }
            .onDisappear {
                discovery.stop()
            }
            .onChange(of: serverURL) { _, _ in
                testResult = nil
            }
        }
    }

    private var connectionSection: some View {
        Section("Server") {
            TextField("192.168.1.10:3000", text: $serverURL)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()

            Button {
                connect()
            } label: {
                Label("Verbinden", systemImage: "link")
            }
            .disabled(serverURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

            Button {
                testConnection()
            } label: {
                Label(isTesting ? "Teste Verbindung..." : "Verbindung testen", systemImage: "bolt.horizontal")
            }
            .disabled(isTesting || serverURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

            if let testResult {
                Label(testResult.message, systemImage: testResult.success ? "checkmark.circle.fill" : "xmark.circle.fill")
                    .font(.caption)
                    .foregroundStyle(testResult.success ? .green : .red)
            }
        }
    }

    private var discoveredServersSection: some View {
        Section("Im Netzwerk gefunden") {
            ForEach(discovery.servers) { server in
                Button {
                    serverURL = server.url
                    connect()
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(server.name)
                                .foregroundStyle(.primary)
                            Text(server.url)
                                .font(.caption.monospaced())
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
    }

    private var feedbackSection: some View {
        Section("Cue-Feedback") {
            Toggle("Haptisches Feedback", isOn: $hapticsEnabled)
            Toggle("Bildschirmflash", isOn: $screenFlashEnabled)
        }
    }

    private var listeningSection: some View {
        Section {
            Toggle("Bei Cue melden", isOn: $cueAlertEnabled)
                .task(id: cueAlertEnabled) {
                    guard cueAlertEnabled else { notificationsDenied = false; return }
                    notificationsDenied = await !HapticManager.requestPermission()
                }
            if notificationsDenied {
                Text("Mitteilungen sind für QLyst ausgeschaltet. Bitte in den iOS-Einstellungen erlauben.")
                    .font(.caption)
                    .foregroundStyle(.red)
            }
            if cueAlertEnabled {
                Button("Alarm testen (in 5 Sekunden)") {
                    Task {
                        try? await Task.sleep(for: .seconds(5))
                        HapticManager.notify(CueModel(id: "test", tc: "00:00:00:00", title: "Testalarm", message: "So meldet sich ein Cue.", color: "#f59e0b"))
                        HapticManager.alarm()
                    }
                }
            }
        } header: {
            Text("Beim Mithören")
        } footer: {
            let times = client.masterData.listening
            Text("Mithören startest und beendest du im Tab „Live“. Es endet auch, wenn du das Banner oder die App wegwischst, und von selbst \(ListeningRule.label(times.afterLastCue)) nach deinem letzten Cue, in Pausen nach \(ListeningRule.label(times.pause)), spätestens nach \(ListeningRule.label(times.maximum)). „Bei Cue melden“ vibriert dreimal und zeigt eine Mitteilung, auch auf der Apple Watch. Der grobe Standort dient nur dazu, dass iOS Updates zulässt; er wird nicht gespeichert oder gesendet.")
        }
    }

    private var statusSection: some View {
        Section("Status") {
            LabeledContent("Verbindung") {
                Text(statusText)
                    .foregroundStyle(statusColor)
            }

            LabeledContent("Timecode") {
                Text(client.currentTc)
                    .font(.body.monospaced())
                    .monospacedDigit()
            }

            if client.connectionState != .disconnected {
                Button("Verbindung trennen", role: .destructive) {
                    runtime.stopListening()
                    client.disconnect()
                }
            }

            if let error = client.lastError {
                Text(error)
                    .font(.caption)
                    .foregroundStyle(.red)
            }
        }
    }

    private var statusText: String {
        switch client.connectionState {
        case .connected: "Verbunden"
        case .connecting: "Verbindet..."
        case .disconnected: "Getrennt"
        }
    }

    private var statusColor: Color {
        switch client.connectionState {
        case .connected: .green
        case .connecting: .yellow
        case .disconnected: .red
        }
    }

    private func connect() {
        let value = serverURL.trimmingCharacters(in: .whitespacesAndNewlines)
        serverURL = value
        client.connect(serverURL: value)
    }

    private func testConnection() {
        guard let url = healthURL else {
            testResult = TestResult(success: false, message: "Ungültige Server-Adresse")
            return
        }

        isTesting = true
        testResult = nil
        var request = URLRequest(url: url)
        request.timeoutInterval = 5

        URLSession.shared.dataTask(with: request) { data, response, error in
            DispatchQueue.main.async {
                isTesting = false
                guard error == nil,
                      let response = response as? HTTPURLResponse,
                      response.statusCode == 200,
                      let data,
                      let health = try? JSONDecoder().decode(HealthResponse.self, from: data),
                      health.ok
                else {
                    testResult = TestResult(success: false, message: "Server nicht erreichbar")
                    return
                }

                testResult = TestResult(success: true, message: "Server erreichbar - \(health.tc)")
            }
        }.resume()
    }

    private var healthURL: URL? {
        var address = serverURL.trimmingCharacters(in: .whitespacesAndNewlines)
        address = address.replacingOccurrences(of: "ws://", with: "http://")
        address = address.replacingOccurrences(of: "wss://", with: "https://")
        if !address.hasPrefix("http://") && !address.hasPrefix("https://") {
            address = "http://\(address)"
        }
        guard var components = URLComponents(string: address) else { return nil }
        components.path = "/api/health"
        components.query = nil
        components.fragment = nil
        return components.url
    }
}

/// Eigene Ansicht, damit der laufende Timecode ein offenes Auswahlmenü nicht neu zeichnet.
/// Deshalb kommt der Client nur als Verweis herein, nicht als beobachtetes Objekt.
private struct ViewerSection: View {
    let client: TCWSClient
    let access: Access?
    let isGated: Bool
    let serverPositions: [String: [String]]
    let gewerke: [Gewerk]

    @AppStorage(Viewer.gewerkKey) private var gewerk = ""
    @AppStorage(Viewer.positionKey) private var position = ""

    var body: some View {
        Section {
            if isGated {
                if let access {
                    LabeledContent("Angemeldet als") { Text(access.label) }
                } else {
                    Text("Nicht angemeldet. Passwort im Tab „Live“ eingeben.")
                        .foregroundStyle(.secondary)
                }
            }

            if !isGated || access?.level == .admin {
                Picker("Gewerk", selection: $gewerk) {
                    Text("Alle").tag("")
                    ForEach(gewerke) { Text($0.label).tag($0.id) }
                }
                .onChange(of: gewerk) { _, _ in position = "" }
            }

            if !gewerk.isEmpty, !isGated || access != nil {
                Picker("Position", selection: $position) {
                    // Das Positions-Passwort gibt nur einzelne Positionen frei
                    if !isGated || access?.level != .position { Text("Alle").tag("") }
                    ForEach(positions, id: \.self) { Text($0).tag($0) }
                }
            }

            if isGated, access != nil {
                Button("Abmelden", role: .destructive) { client.logout() }
            }
        } header: {
            Text("Meine Cues")
        } footer: {
            Text("Gilt für Live-Ansicht, Banner, Aufgaben und Alarm auf diesem Gerät. Cues ohne Gewerk sehen alle.")
        }
    }

    private var positions: [String] {
        let known = client.positions(for: gewerk)
        // Gewählte Position auch dann anbieten, wenn sie am Server entfernt wurde
        return position.isEmpty || known.contains(position) ? known : known + [position]
    }
}

private struct TestResult {
    let success: Bool
    let message: String
}

private struct HealthResponse: Codable {
    let ok: Bool
    let tc: String
}
