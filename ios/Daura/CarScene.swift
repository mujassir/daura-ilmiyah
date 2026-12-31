import CarPlay
import UIKit

/// The app on a car's screen: Hifz, and going on with the recitation. The car can start it with no screen on the phone, so nothing here
/// may count on the phone's views. Named in Info.plist (project.yml).
final class CarScene: UIResponder, CPTemplateApplicationSceneDelegate, CPInterfaceControllerDelegate {
    private var car: CPInterfaceController?
    private let list = CPListTemplate(title: "Daura", sections: [])

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didConnect controller: CPInterfaceController) {
        car = controller
        controller.delegate = self
        fill()
        controller.setRootTemplate(list, animated: false, completion: nil)
        Task { @MainActor in
            await MushafModel.shared.loadText() // for the names of the surahs
            fill()
        }
    }

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didDisconnectInterfaceController controller: CPInterfaceController) {
        car = nil
    }

    /// The places move on while something plays.
    func templateWillAppear(_ template: CPTemplate, animated: Bool) {
        if template === list { fill() }
    }

    private func fill() {
        let text = MushafModel.shared.text
        func name(_ surah: Int) -> String { text?.chapter(surah)?.name ?? "Surah \(surah)" }

        let hifz = CPListItem(text: "Hifz", detailText: "\(name(HifzDrill.practised)) · listen, then recite", image: UIImage(systemName: "repeat"))
        hifz.handler = { [weak self] _, done in
            self?.start(done) { try await HifzDrill.start() }
        }
        let place = ListeningPlace.now
        let listen = CPListItem(text: place == nil ? "Listen to the Qur'an" : "Continue listening", detailText: place.map { "\(name($0.surah)) · Ayah \($0.ayah)" },
                                image: UIImage(systemName: "play.circle"))
        listen.handler = { [weak self] _, done in
            self?.start(done) {
                await QuranResume.listen()
                if MushafAudio.shared.error != nil { throw HifzDrill.Failure.noRecitation }
            }
        }
        list.updateSections([CPListSection(items: [hifz, listen])])
    }

    /// The row shows that it is loading until `done` is called.
    private func start(_ done: @escaping () -> Void, _ work: @escaping @MainActor () async throws -> Void) {
        Task { @MainActor in
            defer { done() }
            do {
                try await work()
                guard let car, car.topTemplate !== CPNowPlayingTemplate.shared else { return }
                car.pushTemplate(CPNowPlayingTemplate.shared, animated: true, completion: nil)
            } catch {
                let words = (error as? HifzDrill.Failure).map { String(localized: $0.localizedStringResource) } ?? error.localizedDescription
                let close = CPAlertAction(title: "OK", style: .cancel) { [weak self] _ in self?.car?.dismissTemplate(animated: true, completion: nil) }
                car?.presentTemplate(CPAlertTemplate(titleVariants: [words, "It could not play."], actions: [close]), animated: true, completion: nil)
            }
        }
    }
}
