import SwiftUI

/// Anmeldung wie in der Web-App: Das Passwort bestimmt Admin, Meister oder Gewerk. Beim
/// Positions-Passwort folgt die Wahl der Position.
struct LoginView: View {
    // Nur als Verweis: Der laufende Timecode soll die Eingabe nicht ständig neu zeichnen.
    let client: TCWSClient
    let access: Access?
    let positions: [String]

    @State private var password = ""
    @State private var error: String?
    @State private var isBusy = false
    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(spacing: 22) {
            Spacer()
            if let access {
                Text(access.label)
                    .font(.custom("Lexend", size: 26).weight(.semibold))
                positionStep
            } else {
                Text("Q\(Text("Lyst").foregroundStyle(.orange))")
                    .font(.custom("Lexend", size: 38).weight(.semibold))
                    .accessibilityLabel("QLyst")
                passwordStep
            }
            Spacer()
            Spacer()
        }
        .padding(.horizontal, 28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.black)
    }

    private var passwordStep: some View {
        VStack(spacing: 14) {
            SecureField("Passwort", text: $password)
                .textContentType(.password)
                .submitLabel(.go)
                .focused($isFocused)
                .onSubmit(submit)
                .multilineTextAlignment(.center)
                .padding(.vertical, 14)
                .background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            if let error {
                Text(error)
                    .font(.custom("Lexend", size: 13))
                    .foregroundStyle(.red)
            }
            Button(action: submit) {
                Text(isBusy ? "Prüfe…" : "Weiter")
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
            }
            .buttonStyle(.borderedProminent)
            .disabled(password.isEmpty || isBusy)
        }
    }

    private var positionStep: some View {
        VStack(spacing: 10) {
            Text("Welche Position?")
                .font(.custom("Lexend", size: 13))
                .foregroundStyle(.secondary)
            ForEach(positions, id: \.self) { position in
                Button {
                    Viewer(gewerk: access?.gewerk ?? "", position: position).store()
                    client.refreshViewer()
                } label: {
                    Text(position)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.bordered)
            }
            Button("Anderes Passwort") { client.logout() }
                .font(.custom("Lexend", size: 13))
                .padding(.top, 10)
        }
    }

    private func submit() {
        guard !password.isEmpty, !isBusy else { return }
        isBusy = true
        error = nil
        Task {
            do {
                try await client.login(password: password)
            } catch {
                self.error = error.localizedDescription
            }
            password = ""
            isBusy = false
        }
    }
}
