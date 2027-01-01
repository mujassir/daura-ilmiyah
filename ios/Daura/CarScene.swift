import CarPlay
import UIKit

/// Daura on the car's screen: three tabs, with Hifz and the recitation, the surahs and the parahs, then Now Playing. The car
/// can start the app by itself, with nothing on the phone's screen, so this needs nothing that the app's own screens load.
final class CarScene: UIResponder, CPTemplateApplicationSceneDelegate, CPInterfaceControllerDelegate, CPNowPlayingTemplateObserver {
    private var controller: CPInterfaceController?
    private let surahs = CarScene.tab("Surahs", symbol: "book")
    private let parahs = CarScene.tab("Parahs", symbol: "square.stack")
    private var surahRows: [(id: Int, item: CPListItem)] = []
    private var parahRows: [(id: Int, item: CPListItem)] = []

    private lazy var hifz = row("Hifz", symbol: "repeat") { try await HifzDrill.start() }

    private lazy var listening = row("Continue Recite", symbol: "play.circle") {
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
        let home = Self.tab("Daura", symbol: "house")
        home.updateSections([CPListSection(items: [hifz, listening])])
        // From Now Playing back to the lists, to change what plays.
        let player = CPNowPlayingTemplate.shared
        player.upNextTitle = "Surahs"
        player.isUpNextButtonEnabled = true
        player.add(self)
        interfaceController.setRootTemplate(CPTabBarTemplate(templates: [home, surahs, parahs]), animated: false, completion: nil)
        Task {
            await MushafModel.shared.loadText()
            fillLists()
            refresh()
        }
    }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        CPNowPlayingTemplate.shared.remove(self)
        controller = nil
    }

    func nowPlayingTemplateUpNextButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        (controller?.rootTemplate as? CPTabBarTemplate)?.select(surahs)
        controller?.popToRootTemplate(animated: true, completion: nil)
    }

    func templateWillAppear(_ aTemplate: CPTemplate, animated: Bool) {
        if !(aTemplate is CPNowPlayingTemplate) { refresh() }
    }

    private static func tab(_ title: String, symbol: String) -> CPListTemplate {
        let list = CPListTemplate(title: title, sections: [])
        list.tabTitle = title
        list.tabImage = UIImage(systemName: symbol)
        return list
    }

    // MARK: Surahs and parahs

    private func fillLists() {
        guard let text = MushafModel.shared.text else { return }
        surahRows = text.chapters.map { chapter in
            (chapter.id, row("\(chapter.id). \(chapter.name)", detail: "\(chapter.meaning) · \(chapter.ayahs) ayat") {
                try await Self.listen(surah: chapter.id, ayah: 1)
            })
        }
        parahRows = Parah.all(matching: "", indoPak: IndoPakParahs().wrappedValue).map { parah in
            (parah.id, row("\(parah.title) · \(parah.name)", detail: parah.span) {
                try await Self.listen(surah: parah.surah.id, ayah: parah.ayah)
            })
        }
        fill(surahs, with: surahRows, named: "Surahs")
        fill(parahs, with: parahRows, named: "Parahs")
    }

    /// Recites from there, and on through what follows, as the app does.
    private static func listen(surah: Int, ayah: Int) async throws {
        guard let text = MushafModel.shared.text, let verse = text.verseIndex(surah: surah, ayah: ayah) else { return }
        let audio = MushafAudio.shared
        await audio.play(fromVerse: verse, text: text)
        if audio.state == .idle, let error = audio.error { throw HifzDrill.Failure(message: error) }
        WidgetSync.refresh()
    }

    /// Some cars show only a few rows, and leave out the rest without a word: there the list is one of smaller lists.
    private func fill(_ list: CPListTemplate, with rows: [(id: Int, item: CPListItem)], named name: String) {
        let parts = Self.parts(of: rows.count, limit: Int(CPListTemplate.maximumItemCount))
        guard parts.count > 1 else {
            list.updateSections([CPListSection(items: rows.map(\.item))])
            return
        }
        list.updateSections([CPListSection(items: parts.map { part in
            let title = "\(name) \(rows[part.lowerBound].id)–\(rows[part.upperBound - 1].id)"
            let item = CPListItem(text: title, detailText: nil)
            item.accessoryType = .disclosureIndicator
            item.handler = { [weak self] _, done in
                let inner = CPListTemplate(title: title, sections: [CPListSection(items: rows[part].map(\.item))])
                self?.controller?.pushTemplate(inner, animated: true) { _, _ in done() }
            }
            return item
        })])
    }

    /// Rows cut into lists of no more than `limit`: one when they all fit.
    nonisolated static func parts(of count: Int, limit: Int) -> [Range<Int>] {
        let limit = max(1, limit)
        return stride(from: 0, to: count, by: limit).map { $0..<min($0 + limit, count) }
    }

    /// Under each row of the first tab, where it goes on: the ayat may have been chosen anew on the phone. In the lists, what plays.
    private func refresh() {
        guard let text = MushafModel.shared.text else { return }
        hifz.setDetailText(HifzDrill.summary)
        let place = ListeningPlace.now.flatMap { place in text.chapter(place.surah).map { "\($0.name) · Ayah \(place.ayah)" } }
        listening.setDetailText(place ?? QuranResume.place)

        let audio = MushafAudio.shared
        let verse = audio.drill == nil ? audio.word.map { text.verseIndex(forWord: $0) } : nil
        let surah = verse.map { text.verseSurah[$0] }
        let parah = verse.flatMap { verse in
            text.parahs(indoPak: IndoPakParahs().wrappedValue).last { (text.verseIndex(surah: $0.surah, ayah: $0.ayah) ?? 0) <= verse }?.juz
        }
        for row in surahRows { row.item.isPlaying = row.id == surah }
        for row in parahRows { row.item.isPlaying = row.id == parah }
    }

    private func row(_ title: String, detail: String? = nil, symbol: String? = nil, start: @escaping @MainActor () async throws -> Void) -> CPListItem {
        let item = CPListItem(text: title, detailText: detail, image: symbol.flatMap { UIImage(systemName: $0) })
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
