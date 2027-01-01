import SwiftUI

/// A screen of Daura that search can open, found by its name on the device. Nothing of it is asked of the AI.
enum AskScreen: String, CaseIterable, Identifiable {
    case prayer, tracker, salah, alert, qibla, tasbeeh
    case reading, mushaf15, mushaf16, mushafMadinah
    case qaida, nazra, hifz, arabic, duas, hadith, tazkiyah
    case recitations, tajweed, whatsNew, settings

    /// `other` is what matched, when it was not the title: "Learn · also called namaz".
    struct Match: Identifiable, Equatable {
        var screen: AskScreen
        var other: String?
        /// The whole question is its name, so there is nothing else to look for.
        var isWhole = false
        var id: String { screen.rawValue }
    }

    var id: String { rawValue }

    @MainActor var title: String {
        switch self {
        case .alert: "Salah Alert"
        case .reading: "Read the Qur’an"
        case .recitations: "Offline Recitations"
        case .tajweed: "Tajweed Colours"
        case .whatsNew: "What’s New"
        default: section?.title ?? ""
        }
    }

    /// Where it is found without searching.
    var place: String {
        switch self {
        case .prayer, .tracker, .qibla, .tasbeeh: "Today"
        case .reading, .mushaf15, .mushaf16, .mushafMadinah: "Qur’an"
        case .salah, .qaida, .nazra, .hifz, .arabic, .duas, .tazkiyah: "Learn"
        case .hadith: "Hadith"
        case .alert, .recitations, .tajweed, .whatsNew: "Settings"
        case .settings: "Daura"
        }
    }

    @MainActor var symbol: String {
        switch self {
        case .alert: "bell.fill"
        case .reading: "book.fill"
        case .recitations: "arrow.down.circle.fill"
        case .tajweed: "paintpalette.fill"
        case .whatsNew: "sparkles"
        default: section?.symbol ?? "square"
        }
    }

    var tint: Color {
        switch self {
        case .alert: .red
        case .reading: Palette.green
        case .recitations: .blue
        case .tajweed: .purple
        case .whatsNew: .orange
        default: section?.tint ?? Palette.green
        }
    }

    /// Its place in the iPad's sidebar, which has a name, a symbol and a colour for it already.
    private var section: PadSection? {
        switch self {
        case .prayer: .prayer
        case .tracker: .tracker
        case .salah: .salah
        case .qibla: .qibla
        case .tasbeeh: .tasbeeh
        case .mushaf15: .mushaf15
        case .mushaf16: .mushaf16
        case .mushafMadinah: .mushafMadinah
        case .qaida: .qaida
        case .nazra: .nazra
        case .hifz: .hifz
        case .arabic: .arabic
        case .duas: .duas
        case .hadith: .hadith
        case .tazkiyah: .tazkiyah
        case .settings: .settings
        case .alert, .reading, .recitations, .tajweed, .whatsNew: nil
        }
    }

    /// What else people call it, in English, Roman Urdu, Urdu and Arabic.
    var others: [String] {
        switch self {
        case .prayer: ["prayer times", "salah times", "namaz times", "namaz ke auqat", "fajr", "dhuhr", "zuhr", "asr", "maghrib", "isha", "نماز کے اوقات", "اوقات نماز", "أوقات الصلاة", "مواقيت الصلاة"]
        case .tracker: ["prayer tracker", "salah tracker", "namaz tracker", "prayer log", "نماز کا ریکارڈ"]
        case .salah: ["learn salah", "learn prayer", "prayer", "how to pray", "namaz", "salat", "learn namaz", "نماز سیکھیں", "نماز", "تعلم الصلاة", "الصلاة"]
        case .alert: ["prayer alerts", "salah alert", "adhan", "azan", "iqamah times", "notifications", "reminders", "اذان", "اقامت", "الأذان"]
        case .qibla: ["qibla", "kaaba", "direction", "compass", "kiblah", "قبلہ", "القبلة"]
        case .tasbeeh: ["tasbeeh", "tasbih", "dhikr", "zikr", "azkar", "تسبیح", "ذکر", "اذکار", "تسبيح", "الأذكار"]
        case .reading: ["read the quran", "quran", "flowing text", "tilawat", "قرآن", "قرآن پڑھیں", "القرآن"]
        case .mushaf15: ["15 line mushaf", "fifteen line", "mushaf", "مصحف"]
        case .mushaf16: ["16 line mushaf", "sixteen line", "mushaf", "مصحف"]
        case .mushafMadinah: ["madinah mushaf", "medina mushaf", "mushaf", "مصحف المدينة", "مصحف"]
        case .qaida: ["noorani qaida", "nurani qaida", "alphabet", "letters", "نورانی قاعدہ", "القاعدة النورانية"]
        case .nazra: ["nazra", "practice tilawat", "recite", "ناظرہ قرآن", "ناظرہ"]
        case .hifz: ["hifz", "memorize", "memorise", "حفظ", "حفظ قرآن"]
        case .arabic: ["learn arabic", "arabic language", "عربی سیکھیں", "تعلم العربية"]
        case .duas: ["duas", "supplications", "دعائیں", "أدعية"]
        case .hadith: ["hadith", "hadees", "hadith books", "bukhari", "muslim", "احادیث", "حدیث", "الحديث"]
        case .tazkiyah: ["self tazkiyah", "tazkia", "self review", "تزکیہ نفس", "تزكية النفس"]
        case .recitations: ["offline recitations", "download reciters", "reciters", "qari", "قاری"]
        case .tajweed: ["tajweed colours", "tajweed colors", "tajwid", "تجوید", "التجويد"]
        case .whatsNew: ["whats new", "new features", "updates"]
        case .settings: ["settings", "options", "preferences", "location", "dark mode", "language", "ترتیبات", "الإعدادات"]
        }
    }

    /// A child's profile opens what is on their own Today and Learn, and nothing else.
    @MainActor static var allowed: [AskScreen] {
        let places = ChildStore.shared.places
        return allCases.filter { screen in
            switch screen {
            case .qaida: places.contains(.qaida)
            case .nazra: places.contains(.nazra)
            case .hifz: places.contains(.hifz)
            case .arabic: ArabicStore.isShown && !Family.isChildDevice
            case .prayer, .tracker, .qibla, .tasbeeh, .reading: true
            default: !Family.isChildDevice
            }
        }
    }

    @MainActor @ViewBuilder var destination: some View {
        switch self {
        case .prayer: PrayerTimesView()
        case .tracker: PrayerHistoryView()
        case .salah: SalahView()
        case .alert: SalahAlertView()
        case .qibla: QiblaView()
        case .tasbeeh: TasbeehView()
        case .reading: FlowingReaderView()
        case .mushaf15: MushafReaderView(kind: .fifteen)
        case .mushaf16: MushafReaderView(kind: .sixteen)
        case .mushafMadinah: MushafReaderView(kind: .madinah)
        case .qaida: QaidaHomeView()
        case .nazra: NazraView()
        case .hifz: HifzView()
        case .arabic: ArabicHomeView()
        case .duas: LearnDuaView()
        case .hadith: LearnDuaView(book: .hadith)
        case .tazkiyah: TazkiyahView()
        case .recitations: OfflineRecitationsView()
        case .tajweed: TajweedColoursView()
        case .whatsNew: WhatsNewView()
        case .settings: SettingsView(showsDone: false)
        }
    }

    // MARK: Finding

    /// The screens a question names. While someone types, the last word may be only begun.
    @MainActor static func find(_ question: String, typing: Bool, limit: Int = 4) -> [Match] {
        find(question, typing: typing, among: named, limit: limit)
    }

    @MainActor static var named: [(screen: AskScreen, title: String)] { allowed.map { ($0, $0.title) } }

    nonisolated static func find(_ question: String, typing: Bool, among screens: [(screen: AskScreen, title: String)], limit: Int = 4) -> [Match] {
        let all = AskLibrary.words(question)
        let wanted = all.filter { !asking.contains($0) }
        guard let last = wanted.last, typing ? last.count >= 2 : true else { return [] }

        /// 3 for the whole name, 2 when it starts with the words, 1 when it has them; nil when it does not.
        func fit(_ name: String) -> Int? {
            let words = AskLibrary.words(name)
            if words == wanted || words == all { return 3 }
            // Not typed but said or sent: a longer question that only mentions a screen is about something else.
            guard typing else { return nil }
            var left = words
            for (at, word) in wanted.enumerated() {
                let isLast = at == wanted.count - 1
                guard let found = left.firstIndex(where: { $0 == word || (isLast && $0.hasPrefix(word)) }) else { return nil }
                left.remove(at: found)
            }
            return words.first?.hasPrefix(wanted[0]) == true ? 2 : 1
        }

        var found: [(match: Match, score: Int, at: Int)] = []
        for (at, one) in screens.enumerated() {
            let title = fit(one.title)
            let other = one.screen.others.compactMap { name in fit(name).map { (name: name, fit: $0) } }.max { $0.fit < $1.fit }
            guard let best = [title, other?.fit].compactMap({ $0 }).max() else { continue }
            let named = title == nil ? other?.name : nil
            found.append((Match(screen: one.screen, other: named, isWhole: best == 3), best * 2 + (title == nil ? 0 : 1), at))
        }
        return found.sorted { $0.score == $1.score ? $0.at < $1.at : $0.score > $1.score }.prefix(limit).map(\.match)
    }

    /// What is said around a screen's name: "open the qibla", "نماز کے اوقات دکھائیں".
    nonisolated fileprivate static let asking = Set(AskLibrary.words("""
        open show go take me to the my screen page please \
        kholo kholein dikhao dikhaein \
        کھولو کھولیں دکھاؤ دکھائیں دکھاو \
        افتح اعرض
        """))
}

/// Questions to finish what someone is typing: "pray" becomes "Ayat about prayer".
enum AskTopic {
    nonisolated static let topics = ["patience", "prayer", "parents", "paradise", "gratitude", "good character", "charity", "forgiveness", "fasting", "friendship",
                                 "kindness", "knowledge", "marriage", "death", "honesty", "hope", "hardship", "anger", "backbiting", "trust in Allah", "repentance",
                                 "neighbours", "orphans", "the Day of Judgement", "zakat", "hajj", "sabr", "shukr", "tawakkul"]

    /// The subject of a short question in Latin letters; nil for anything longer or in other letters, which is asked as it is.
    nonisolated static func subject(_ typed: String) -> String? {
        let subject = AskLibrary.subject(typed).lowercased().split(separator: " ")
            .filter { !AskLibrary.words(String($0)).allSatisfy(AskScreen.asking.contains) }.joined(separator: " ")
        guard subject.count >= 3, subject.split(separator: " ").count <= 2, subject.allSatisfy({ $0.isASCII && ($0.isLetter || $0 == " ") }) else { return nil }
        guard !["hadith", "hadees", "surah"].contains(where: { subject.contains($0) }) else { return nil }
        return topics.first { $0.lowercased().hasPrefix(subject) } ?? subject
    }
}

/// Something searched for or opened before, as it is shown under Recent.
struct AskRecent: Identifiable, Equatable {
    enum Kind: Equatable { case screen(AskScreen), ayat, hadith, other }

    /// As it is kept, to take it away again: "open tasbeeh" and "Tasbeeh" are one, the screen.
    var kept: [String]
    var kind: Kind
    var text: String { kept[0] }
    var id: String { if case .screen(let screen) = kind { "screen " + screen.rawValue } else { text } }

    /// Newest first. What only names a screen of Daura is that screen, once.
    nonisolated static func list(_ kept: String, screens: [(screen: AskScreen, title: String)]) -> [AskRecent] {
        var found: [AskRecent] = []
        for text in RecentSearches.list(kept) {
            let item = AskRecent(kept: [text], kind: kind(text, screens: screens))
            if let at = found.firstIndex(where: { $0.id == item.id }) { found[at].kept.append(text) } else { found.append(item) }
        }
        return found
    }

    nonisolated private static func kind(_ text: String, screens: [(screen: AskScreen, title: String)]) -> Kind {
        // "Mushaf" is the name of three: that is a search, not one of them.
        let named = AskScreen.find(text, typing: false, among: screens).filter(\.isWhole)
        if let title = named.first(where: { match in screens.contains { $0.screen == match.screen && $0.title.caseInsensitiveCompare(text) == .orderedSame } }) { return .screen(title.screen) }
        if named.count == 1 { return .screen(named[0].screen) }
        let words = Set(AskLibrary.words(text))
        if !words.isDisjoint(with: hadithWords) { return .hadith }
        return !words.isDisjoint(with: ayatWords) || text.contains(/^\s*\d+\s*:\s*\d+\s*$/) ? .ayat : .other
    }

    nonisolated private static let hadithWords = Set(AskLibrary.words("hadith hadees hadis ahadith حديث حدیث احادیث أحاديث"))
    nonisolated private static let ayatWords = Set(AskLibrary.words("ayah ayat verse verses surah quran آیت آیات آية آيات سورہ سورة قرآن القرآن"))

    /// What is kept without this one.
    nonisolated func removed(from all: String) -> String {
        RecentSearches.list(all).filter { !kept.contains($0) }.joined(separator: "\n")
    }
}
