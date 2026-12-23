import Foundation

/// Adresse des QLyst-Servers. Liegt getrennt vom WebSocket-Client, weil auch die
/// Knöpfe der Live Activity (App Intent) den Server direkt ansprechen.
enum ServerAddress {
    static var stored: String {
        let value = UserDefaults.standard.string(forKey: "serverURL")?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !value.isEmpty { return value }
#if targetEnvironment(simulator) || targetEnvironment(macCatalyst)
        return "127.0.0.1:3000"
#else
        return ""
#endif
    }

    static func httpURL(_ server: String, path: String) -> URL? {
        guard !server.isEmpty else { return nil }
        var address = server
            .replacingOccurrences(of: "ws://", with: "http://")
            .replacingOccurrences(of: "wss://", with: "https://")
        if !address.hasPrefix("http://") && !address.hasPrefix("https://") {
            address = "http://\(address)"
        }
        guard var components = URLComponents(string: address) else { return nil }
        components.path = path
        components.query = nil
        components.fragment = nil
        return components.url
    }
}
