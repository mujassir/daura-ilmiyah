import AVFAudio
import MediaPlayer
import ReciteEngine
import UIKit

/// Hears the listener in the silences of a Hifz drill, on the iPhone's own microphone and never the car's, while the sound
/// goes on playing where it was. Nothing it hears changes the drill: it is only written down (`HifzDrillLog`).
///
/// The microphone stays open for the whole drill, as iOS lets no app open it from the background, on a locked phone. What it
/// hears while the reciter recites is thrown away.
@MainActor
final class HifzDrillEar {
    /// Turned off in the settings of the drill.
    static let key = "hifz.carListens"

    private let session = ReciteSession()
    private var go = 0

    var isOpen: Bool { session.isHearing }

    /// Asked for where the drill is set up: a question cannot be answered while driving.
    static var isReady: Bool {
        ReciteModel.saved != nil && AVAudioApplication.shared.recordPermission == .granted
    }

    private static var isWanted: Bool { UserDefaults.standard.object(forKey: key) as? Bool ?? true }

    /// Opens the microphone and makes the audio session ready to play too. False when it cannot, or when it would take the car's
    /// microphone or the sound away from the car: then the drill goes on without listening.
    func open() -> Bool {
        if isOpen { return true }
        guard Self.isWanted, Self.isReady else { return false }
        let audio = AVAudioSession.sharedInstance()
        let wasInCar = audio.currentRoute.outputs.contains { $0.portType == .carAudio }
        do { try session.start(besidePlayer: true) } catch {
            close()
            return false
        }
        let route = audio.currentRoute
        guard !route.inputs.contains(where: { $0.portType == .carAudio }),
              !wasInCar || route.outputs.contains(where: { $0.portType == .carAudio }) else {
            close()
            return false
        }
        return true
    }

    /// The listener's turn at the ayah of the drill, until `rest`.
    func listen(to drill: HifzDrillPlan) {
        rest()
        guard isOpen else { return }
        let mine = go
        Task {
            do {
                let sounds = try await RecitationChecker.surah(drill.surah).only(drill.ayah)
                let id = try await RecitationChecker.shared.begin(sounds, from: 0, keepGoing: true)
                // The reciter's last word may still be on its way out of the car's speakers.
                try await Task.sleep(for: .seconds(AVAudioSession.sharedInstance().outputLatency + 0.3))
                session.forget()
                let checking = Checking(.hifz), count = sounds.ayat.first?.count ?? 0
                while mine == go {
                    guard let piece = session.take() else {
                        try await Task.sleep(for: .milliseconds(50))
                        continue
                    }
                    guard let answer = try await RecitationChecker.shared.feed(piece, id: id), mine == go else { return }
                    let levels = answer.words.reduce(into: [:]) { $0[$1.index] = checking.judge($1).level }
                    if !levels.isEmpty { HifzDrillLog.shared.heard(levels, of: count, in: drill) }
                    if answer.state == .finished { return }
                }
            } catch {} // the drill goes on without it
        }
    }

    /// The reciter's turn.
    func rest() { go += 1 }

    func close() {
        rest()
        session.stop()
    }

    // MARK: The microphone on the car's screen

    /// A microphone with rings that grow, in place of the reciter's picture: Now Playing has no animation of its own.
    static let pictures: [MPMediaItemArtwork] = (0..<4).map { step in
        let size = CGSize(width: 600, height: 600), middle = CGPoint(x: 300, y: 300)
        let image = UIGraphicsImageRenderer(size: size).image { context in
            UIColor(red: 0.07, green: 0.27, blue: 0.15, alpha: 1).setFill()
            context.fill(CGRect(origin: .zero, size: size))
            for ring in 0..<step {
                let radius = 165 + CGFloat(ring) * 50
                UIColor.white.withAlphaComponent(0.55 - CGFloat(ring) * 0.15).setStroke()
                let circle = UIBezierPath(arcCenter: middle, radius: radius, startAngle: 0, endAngle: 2 * .pi, clockwise: true)
                circle.lineWidth = 14
                circle.stroke()
            }
            let symbol = UIImage(systemName: "mic.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 170, weight: .medium))?
                .withTintColor(.white, renderingMode: .alwaysOriginal)
            if let symbol { symbol.draw(at: CGPoint(x: 300 - symbol.size.width / 2, y: 300 - symbol.size.height / 2)) }
        }
        return MPMediaItemArtwork(boundsSize: size) { _ in image }
    }
}
