import Foundation

/// Hifz without touching the phone, as in the car: starts the drill (`HifzDrillPlan`) from what was chosen in Hifz practice.
/// Only for "Myself": it has nothing of a child's lessons, and saves no score.
@MainActor
enum HifzDrill {
    /// Its own place, apart from where somebody listens or reads.
    private static let placeKey = "hifz.drill"
    /// How many turns each ayah gets.
    static let timesKey = "hifz.carTurns"

    /// Said by Siri and shown in the car.
    struct Failure: Error, CustomLocalizedStringResourceConvertible {
        var message: String
        var localizedStringResource: LocalizedStringResource { "\(message)" }
    }

    /// The drill to start: the surah asked for, or the one of Hifz practice, with the ayat ticked there.
    static func plan(surah asked: Int? = nil, in text: MushafText) -> HifzDrillPlan? {
        let defaults = UserDefaults.standard
        let surah = asked ?? max(1, defaults.integer(forKey: "recite.lastSurah"))
        guard let chapter = text.chapter(surah) else { return nil }
        let ticked = (defaults.string(forKey: "hifz.ayat.\(surah)") ?? "").split(separator: ",").compactMap { Int($0) }
        return HifzDrillPlan(surah: surah, count: chapter.ayahs, chosen: ticked,
                            times: defaults.object(forKey: timesKey) as? Int ?? HifzDrillPlan.standardTimes, kept: defaults.string(forKey: placeKey))
    }

    static func keep(_ plan: HifzDrillPlan) { UserDefaults.standard.set(plan.kept, forKey: placeKey) }

    /// Starts the drill, or goes on with it when it is the one that is paused.
    static func start(surah: Int? = nil) async throws {
        await MushafModel.shared.loadText()
        guard let text = MushafModel.shared.text, let plan = plan(surah: surah, in: text) else {
            throw Failure(message: "Daura could not open the Qur'an text.")
        }
        let audio = MushafAudio.shared
        if let running = audio.drill, running.surah == plan.surah, running.ayat == plan.ayat, running.times == plan.times {
            if audio.state == .paused { audio.resume() }
            if audio.state != .idle { return }
        }
        await audio.play(drill: plan, text: text)
        if audio.state == .idle, let error = audio.error { throw Failure(message: error) }
        WidgetSync.refresh()
    }

    /// "Al-Mulk · Ayat 1–5", for the row in the car.
    static var summary: String? {
        guard let text = MushafModel.shared.text, let plan = plan(in: text), let chapter = text.chapter(plan.surah) else { return nil }
        let ayat = plan.ayat.count == chapter.ayahs ? "All \(chapter.ayahs) ayat"
            : "\(plan.ayat.count == 1 ? "Ayah" : "Ayat") \(AyahPicker.ranges(plan.ayat))"
        return "\(chapter.name) · \(ayat)"
    }
}
