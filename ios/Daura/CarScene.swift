import CarPlay
import UIKit

/// Daura on the car's screen: a list with Hifz and the recitation, then Now Playing. The car can start the app by itself,
/// with nothing on the phone's screen, so this needs nothing that the app's own screens load.
final class CarScene: UIResponder, CPTemplateApplicationSceneDelegate, CPInterfaceControllerDelegate {
    private var controller: CPInterfaceController?

    private lazy var hifz = row("Hifz", symbol: "repeat") { try await HifzDrill.start() }

    private lazy var listening = row("Continue listening", symbol: "play.circle") {
        let audio = MushafAudio.shared
        if audio.drill == nil, audio.state == .paused {
            audio.resume()
        } else if audio.drill != nil || audio.state == .idle {
            await QuranResume.listen()
        }
        if audio.state == .idle, let error = audio.error { throw HifzDrill.Failure(message: error) }
    }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didConnect interfaceController: CPInterfaceController) {
        controller = interfaceController
        interfaceController.delegate = self
        let list = CPListTemplate(title: "Daura", sections: [CPListSection(items: [hifz, listening])])
        interfaceController.setRootTemplate(list, animated: false, completion: nil)
        Task {
            await MushafModel.shared.loadText()
            refresh()
        }
    }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        controller = nil
    }

    func templateWillAppear(_ aTemplate: CPTemplate, animated: Bool) {
        if aTemplate is CPListTemplate { refresh() }
    }

    /// Under each row, where it goes on. The ayat may have been chosen anew on the phone.
    private func refresh() {
        guard let text = MushafModel.shared.text else { return }
        hifz.setDetailText(HifzDrill.summary)
        let place = ListeningPlace.now.flatMap { place in text.chapter(place.surah).map { "\($0.name) · Ayah \(place.ayah)" } }
        listening.setDetailText(place ?? QuranResume.place)
    }

    private func row(_ title: String, symbol: String, start: @escaping @MainActor () async throws -> Void) -> CPListItem {
        let item = CPListItem(text: title, detailText: nil, image: UIImage(systemName: symbol))
        item.handler = { [weak self] _, done in
            Task { @MainActor in
                do {
                    try await start()
                    self?.showPlayer()
                } catch {
                    self?.say((error as? HifzDrill.Failure)?.message ?? "The recitation could not play.")
                }
                done() // the row shows that it is loading until then
            }
        }
        return item
    }

    private func showPlayer() {
        let player = CPNowPlayingTemplate.shared
        // iOS may have opened it already, and pushing it twice is an error.
        guard let controller, !controller.templates.contains(where: { $0 === player }) else { return }
        controller.pushTemplate(player, animated: true, completion: nil)
    }

    private func say(_ message: String) {
        guard let controller, controller.presentedTemplate == nil else { return }
        let close = CPAlertAction(title: "OK", style: .cancel) { [weak controller] _ in
            controller?.dismissTemplate(animated: true, completion: nil)
        }
        controller.presentTemplate(CPAlertTemplate(titleVariants: [message], actions: [close]), animated: true, completion: nil)
    }
}
