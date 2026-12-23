import Foundation

/// Abhaken ohne laufenden WebSocket-Client (Knopf in der Live Activity).
enum ChecklistAPI {
    /// Hakt einen Punkt ab und liefert die Liste, wie der Server sie gespeichert hat.
    /// Sie wird vorher frisch geholt, damit Haken anderer Geräte erhalten bleiben:
    /// Der Server ersetzt beim Speichern alle Punkte.
    static func check(showId: String, checklistId: String, itemId: String) async throws -> ChecklistModel {
        let server = ServerAddress.stored
        guard let showURL = ServerAddress.httpURL(server, path: "/api/shows/\(showId)"),
              let listURL = ServerAddress.httpURL(server, path: "/api/shows/\(showId)/checklists/\(checklistId)")
        else { throw URLError(.badURL) }

        let show = try JSONDecoder().decode(ShowModel.self, from: try await send(URLRequest(url: showURL)))
        guard var checklist = show.checklists?.first(where: { $0.id == checklistId }) else {
            throw URLError(.resourceUnavailable)
        }
        guard let index = checklist.items.firstIndex(where: { $0.id == itemId }) else { return checklist }
        checklist.items[index].checked = true

        var request = URLRequest(url: listURL)
        request.httpMethod = "PUT"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(["items": checklist.items])
        return try JSONDecoder().decode(ChecklistModel.self, from: try await send(request))
    }

    private static func send(_ request: URLRequest) async throws -> Data {
        var request = request
        request.timeoutInterval = 6
        request.cachePolicy = .reloadIgnoringLocalCacheData
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return data
    }
}
