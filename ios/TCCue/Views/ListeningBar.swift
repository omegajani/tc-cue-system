import SwiftUI

/// Mithören an- und ausschalten. Eigene Ansicht, damit der laufende Timecode sie nicht
/// ständig neu zeichnet.
struct ListeningBar: View {
    @EnvironmentObject private var runtime: ShowRuntime
    @EnvironmentObject private var keeper: BackgroundKeeper
    @ObservedObject private var liveActivity = LiveActivityManager.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if keeper.isListening { listening } else { startButton }
            if let problem {
                Text(problem)
                    .font(.custom("Lexend", size: 11))
                    .foregroundStyle(.red)
                    .padding(.horizontal, 6)
            }
        }
        .padding(.bottom, 9)
    }

    private var startButton: some View {
        // Läuft schon Timecode, soll man das Starten nicht vergessen
        let urgent = keeper.isTimecodeRunning
        return Button { runtime.startListening() } label: {
            Label(urgent ? "Timecode läuft – Mithören starten" : "Mithören starten", systemImage: "ear")
                .font(.custom("Lexend", size: 14).weight(.semibold))
                .foregroundStyle(urgent ? .black : .white)
                .frame(maxWidth: .infinity, minHeight: 46)
                .background(urgent ? Color.orange : .white.opacity(0.1), in: shape)
        }
        .buttonStyle(.plain)
        .accessibilityHint("Zeigt Cues als Banner, auch bei gesperrtem Handy")
    }

    private var listening: some View {
        HStack(spacing: 10) {
            Image(systemName: "ear.fill").foregroundStyle(.green)
            VStack(alignment: .leading, spacing: 1) {
                Text("Hört mit")
                    .font(.custom("Lexend", size: 14).weight(.semibold))
                if let endsAt = keeper.endsAt {
                    Text("Ohne Timecode bis \(endsAt, format: .dateTime.hour().minute())")
                        .font(.custom("Lexend", size: 10))
                        .foregroundStyle(.secondary)
                }
            }
            Spacer()
            Button { runtime.stopListening() } label: {
                Text("Beenden")
                    .font(.custom("Lexend", size: 13).weight(.semibold))
                    .padding(.horizontal, 14)
                    .frame(minHeight: 34)
                    .background(.white.opacity(0.14), in: Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(.leading, 14)
        .padding(.trailing, 6)
        .frame(maxWidth: .infinity, minHeight: 46)
        .background(.green.opacity(0.14), in: shape)
    }

    private var shape: RoundedRectangle { RoundedRectangle(cornerRadius: 16, style: .continuous) }

    private var problem: String? {
        guard keeper.isListening else { return nil }
        if let problem = liveActivity.problem { return problem }
        if keeper.locationMissing {
            return "Standort ist für QLyst nicht erlaubt. Ohne ihn bleibt das Banner bei gesperrtem Handy stehen. Bitte in den iOS-Einstellungen „Beim Verwenden der App“ wählen."
        }
        return keeper.lastError
    }
}
