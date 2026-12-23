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
/// iOS kann beides unterbrechen (App weggewischt). Das Banner zeigt dann „STAND hh:mm".
@MainActor
final class BackgroundKeeper: NSObject, ObservableObject {
    /// Nach dem letzten Timecode weiterlaufen, damit die Pause den Betrieb nicht beendet.
    static let afterTimecode: TimeInterval = 45 * 60
    /// Dauer, wenn vor der Show von Hand eingeschaltet wird.
    static let showLength: TimeInterval = 5 * 3600

    @Published private(set) var activeUntil: Date?
    @Published private(set) var isArmed = false
    @Published private(set) var lastError: String?
    /// Ohne Standortfreigabe bleibt das Banner bei gesperrtem Handy stehen.
    @Published private(set) var locationMissing = false

    private var armedUntil: Date?
    private var timecodeUntil: Date?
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

    var isEnabled: Bool {
        UserDefaults.standard.object(forKey: "backgroundEnabled") as? Bool ?? true
    }

    func arm() {
        armedUntil = Date().addingTimeInterval(Self.showLength)
        update(timecodeRunning: false)
    }

    func disarm() {
        armedUntil = nil
        timecodeUntil = nil
        update(timecodeRunning: false)
    }

    /// Jede Sekunde aufgerufen. Startet die Wiedergabe auch neu, wenn iOS sie angehalten
    /// hat (Anruf, Kopfhörer abgezogen).
    func update(timecodeRunning: Bool, now: Date = Date()) {
        if timecodeRunning { timecodeUntil = now.addingTimeInterval(Self.afterTimecode) }
        if let armedUntil, armedUntil <= now { self.armedUntil = nil }

        let until = isEnabled ? Self.deadline(armed: armedUntil, timecode: timecodeUntil, now: now) : nil
        // Nur bei sichtbarer Änderung veröffentlichen, sonst zeichnet die Oberfläche jede Sekunde neu
        if until.map(Self.minute) != activeUntil.map(Self.minute) { activeUntil = until }
        if isArmed != (armedUntil != nil) { isArmed = armedUntil != nil }

        if until != nil {
            play()
            startLocation()
        } else {
            stop()
            stopLocation()
            askedForLocation = false
        }
    }

    static func deadline(armed: Date?, timecode: Date?, now: Date) -> Date? {
        [armed, timecode].compactMap { $0 }.filter { $0 > now }.max()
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
        if locationMissing == allowed { locationMissing.toggle() }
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

    private func stop() {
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
