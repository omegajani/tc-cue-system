import AVFoundation
import CoreLocation
import Foundation
import UIKit

/// Hält die App bei gesperrtem Handy am Laufen, damit die Live Activity weiter
/// Cues und Timecode bekommt.
///
/// Ohne bezahlten Apple-Account gibt es keine Push-Updates. Deshalb:
/// - Standortdienst mit gröbster Genauigkeit: hält die App wach und erlaubt ihr, das
///   Banner zu aktualisieren. Die Positionen werden verworfen.
/// - Stille Wiedergabe: zweite Absicherung, und Voraussetzung für die Vibration. Allein
///   reicht sie nicht, iOS lehnt Banner-Updates dann ab („only playing background media
///   so is forbidden to update activity"). Musik anderer Apps läuft weiter.
///
/// Läuft nur, solange der Nutzer mithört. Schießt iOS die App ab, zeigt das Banner
/// „ANGEHALTEN · hh:mm".
@MainActor
final class BackgroundKeeper: NSObject, ObservableObject {
    @Published private(set) var isListening = false
    /// Wann es von selbst endet, wenn kein Timecode mehr kommt.
    @Published private(set) var endsAt: Date?
    @Published private(set) var isTimecodeRunning = false
    @Published private(set) var lastError: String?
    /// Ohne Standortfreigabe bleibt das Banner bei gesperrtem Handy stehen.
    @Published private(set) var locationMissing = false

    private var startedAt = Date()
    private var lastTimecodeAt: Date?
    /// Letzter Cue war durch, als der Timecode zuletzt lief. Bleibt so, wenn danach jemand
    /// an den Anfang zurückspult.
    private(set) var showFinished = false
    private var player: AVAudioPlayer?
    private let location = CLLocationManager()
    private var locationSession: CLBackgroundActivitySession?
    private var askedForLocation = false

    override init() {
        super.init()
        location.delegate = self
        location.desiredAccuracy = kCLLocationAccuracyThreeKilometers
        location.pausesLocationUpdatesAutomatically = false
    }

    /// Nur bei geöffneter App aufrufen, sonst lässt iOS weder Banner noch Standortdienst zu.
    func start(now: Date = Date()) {
        guard !isListening else { return }
        startedAt = now
        lastTimecodeAt = nil
        showFinished = false
        isListening = true
    }

    func stop() {
        guard isListening else { return }
        isListening = false
        endsAt = nil
        stopPlaying()
        stopLocation()
        askedForLocation = false
        lastError = nil
        locationMissing = false
    }

    /// Jede Sekunde aufgerufen. Startet die Wiedergabe auch neu, wenn iOS sie angehalten
    /// hat (Anruf, Kopfhörer abgezogen). `false`, wenn die Zeit abgelaufen ist.
    func update(timecodeRunning: Bool, lastCueDone: Bool, hasOpenTask: Bool, now: Date = Date()) -> Bool {
        if isTimecodeRunning != timecodeRunning { isTimecodeRunning = timecodeRunning }
        guard isListening else { return true }

        if timecodeRunning {
            lastTimecodeAt = now
            showFinished = lastCueDone
        } else if lastCueDone {
            showFinished = true
        }
        let end = ListeningRule.endsAt(
            startedAt: startedAt, lastTimecodeAt: lastTimecodeAt,
            lastCueDone: showFinished, hasOpenTask: hasOpenTask
        )
        guard end > now else { return false }
        // Nur bei sichtbarer Änderung veröffentlichen, sonst zeichnet die Oberfläche jede Sekunde neu
        if endsAt.map(Self.minute) != Self.minute(end) { endsAt = end }
        play()
        startLocation()
        return true
    }

    private static func minute(_ date: Date) -> Int { Int(date.timeIntervalSinceReferenceDate / 60) }

    /// Muss im Vordergrund starten, sonst lässt iOS den Standortdienst im Hintergrund nicht zu.
    private func startLocation() {
        let status = location.authorizationStatus
        // Nur einmal und nur bei geöffneter App fragen, sonst geht das Fenster unter.
        if status == .notDetermined, !askedForLocation, UIApplication.shared.applicationState == .active {
            askedForLocation = true
            location.requestWhenInUseAuthorization()
        }
        let allowed = status == .authorizedWhenInUse || status == .authorizedAlways
        let missing = !allowed && status != .notDetermined
        if locationMissing != missing { locationMissing = missing }
        guard allowed, locationSession == nil else { return }
        locationSession = CLBackgroundActivitySession()
        location.allowsBackgroundLocationUpdates = true
        location.startUpdatingLocation()
    }

    private func stopLocation() {
        guard let locationSession else { return }
        location.stopUpdatingLocation()
        locationSession.invalidate()
        self.locationSession = nil
    }

    private func play() {
        if player?.isPlaying == true { return }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, options: .mixWithOthers)
            try session.setActive(true)
            let player = try AVAudioPlayer(data: Self.silence)
            player.numberOfLoops = -1
            guard player.play() else { throw URLError(.cannotLoadFromNetwork) }
            self.player = player
            if lastError != nil { lastError = nil }
        } catch {
            player = nil
            let message = "Hintergrundbetrieb konnte nicht starten"
            if lastError != message { lastError = message }
        }
    }

    private func stopPlaying() {
        guard let player else { return }
        player.stop()
        self.player = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    /// Eine Sekunde Stille als WAV (8 kHz, mono, 16 Bit).
    static let silence: Data = {
        let samples = 8000
        let bytes = UInt32(samples * 2)
        var data = Data()
        func add<T: FixedWidthInteger>(_ value: T) {
            withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) }
        }
        data.append(contentsOf: Array("RIFF".utf8)); add(36 + bytes)
        data.append(contentsOf: Array("WAVEfmt ".utf8)); add(UInt32(16))
        add(UInt16(1)); add(UInt16(1)); add(UInt32(8000)); add(UInt32(16000)); add(UInt16(2)); add(UInt16(16))
        data.append(contentsOf: Array("data".utf8)); add(bytes)
        data.append(Data(count: Int(bytes)))
        return data
    }()
}

extension BackgroundKeeper: CLLocationManagerDelegate {
    // Die Position selbst interessiert nicht, nur dass der Dienst läuft.
    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {}
    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}
