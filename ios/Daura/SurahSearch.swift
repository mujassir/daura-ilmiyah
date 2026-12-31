import Foundation

/// Finds surahs by name however it is spelled: Ya-sin, Yaasin and yaseen are one name, and so are Al Bakara and Al-Baqarah.
/// Also by number, by the English meaning, in Arabic or Urdu, and by the other names people use. Works offline.
struct SurahSearch {
    private struct Entry {
        let id: Int
        let name: String
        let meaning: String
        /// The names as they sound, see `sound`.
        let sounds: [[Character]]
        /// The names in Arabic letters, without vowels.
        let arabic: [String]
    }

    private let entries: [Entry]

    init(_ chapters: [(id: Int, name: String, arabic: String, meaning: String)]) {
        entries = chapters.map { chapter in
            let others = Self.otherNames[chapter.id] ?? []
            return Entry(id: chapter.id, name: chapter.name, meaning: chapter.meaning,
                         sounds: ([chapter.name] + others.filter { !Self.isArabic($0) }).map(Self.sound),
                         arabic: ([chapter.arabic] + others.filter(Self.isArabic)).map(MushafText.normalize))
        }
    }

    /// The numbers of the surahs that fit, the best first.
    func find(_ query: String) -> [Int] {
        let query = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if let number = Int(query) { return entries.filter { $0.id == number }.map(\.id) }
        guard !query.isEmpty else { return entries.map(\.id) }

        let found = Self.isArabic(query) ? findArabic(query) : findLatin(query, as: Self.sound(query))
        if !found.isEmpty || Self.isArabic(query) { return found }
        // The article written on to the name, such as "almulk" or "annisa".
        guard let name = Self.withoutJoinedArticle(query) else { return findTypos(Self.sound(query)) }
        let joined = findLatin(name, as: Self.sound(name))
        return joined.isEmpty ? findTypos(Self.sound(name)) : joined
    }

    // MARK: Ways to match

    private func findLatin(_ query: String, as sound: [Character]) -> [Int] {
        let word = query.lowercased()
        return ranked { entry in
            if !sound.isEmpty, entry.sounds.contains(sound) { return 0 }
            let meaning = entry.meaning.lowercased()
            // "cow" is the surah that means it, before names that only begin alike.
            if meaning.split(whereSeparator: { !$0.isLetter }).contains(where: { $0 == word }) { return 1 }
            if !sound.isEmpty, entry.sounds.contains(where: { $0.starts(with: sound) }) { return 2 }
            if entry.name.localizedCaseInsensitiveContains(query) || meaning.contains(word) { return 3 }
            if sound.count >= 3, entry.sounds.contains(where: { String($0).contains(String(sound)) }) { return 3 }
            return nil
        }
    }

    private func findArabic(_ query: String) -> [Int] {
        var plain = MushafText.normalize(query)
        if plain.hasPrefix("سوره ") { plain = String(plain.dropFirst(5)) }
        guard !plain.isEmpty else { return [] }
        return ranked { entry in
            if entry.arabic.contains(where: { $0 == plain || $0 == "ال" + plain }) { return 0 }
            if entry.arabic.contains(where: { $0.hasPrefix(plain) || $0.hasPrefix("ال" + plain) }) { return 1 }
            return entry.arabic.contains { $0.contains(plain) } ? 2 : nil
        }
    }

    /// Only when nothing else fits: a wrong, missing or extra letter, two in a long name. Also in a name not yet typed to its end.
    private func findTypos(_ sound: [Character]) -> [Int] {
        guard sound.count >= 4 else { return [] }
        let allowed = sound.count < 7 ? 1 : 2
        return ranked { entry in
            entry.sounds.compactMap { name in
                let (whole, start) = Self.distances(sound, name)
                return whole <= allowed ? whole : start <= allowed ? 10 + start : nil
            }.min()
        }
    }

    private func ranked(_ rank: (Entry) -> Int?) -> [Int] {
        entries.compactMap { entry in rank(entry).map { (rank: $0, id: entry.id) } }
            .sorted { ($0.rank, $0.id) < ($1.rank, $1.id) }
            .map(\.id)
    }

    // MARK: Spelling

    private static func isArabic(_ text: String) -> Bool { text.unicodeScalars.contains { (0x0600...0x06FF).contains($0.value) } }

    private static let articles: Set<Substring> = ["al", "an", "ar", "as", "ash", "at", "ath", "ad", "adh", "az", "ul", "el"]
    private static let titles: Set<Substring> = ["surah", "surat", "sura", "surath", "soorah", "soora", "soorat"]

    /// Letters that are written for the same sound, in the order they are replaced.
    private static let same: [(String, String)] = [
        ("ee", "i"), ("oo", "u"), ("ou", "u"), ("aa", "a"), ("ei", "ai"), ("ay", "ai"), ("ey", "ai"), ("aw", "au"), ("ow", "au"),
        ("dh", "z"), ("th", "s"), ("kh", "k"), ("gh", "g"), ("sh", "$"), ("ph", "f"),
        ("q", "k"), ("c", "k"), ("w", "v"), ("o", "u"), ("e", "i"), ("y", "i"),
    ]

    /// A name in one spelling for all the ways it is written: "Yaseen" and "Ya-Sin" are "iasin". Without "Surah" and the article.
    private static func sound(_ name: String) -> [Character] {
        let plain = name.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "en"))
            .filter { !"'’‘`ʿʾʼ".contains($0) }
        var words = plain.split { !$0.isLetter }
        if words.count > 1, titles.contains(words[0]) { words.removeFirst() }
        if words.count > 1, articles.contains(words[0]) { words.removeFirst() }
        var text = words.joined()
        for (written, sound) in same { text = text.replacingOccurrences(of: written, with: sound) }
        var letters: [Character] = []
        for letter in text where letter != letters.last { letters.append(letter) }
        if letters.count > 2, letters.last == "h" { letters.removeLast() }
        return letters
    }

    private static func withoutJoinedArticle(_ query: String) -> String? {
        let plain = query.lowercased()
        for article in ["ash", "adh", "ath", "al", "an", "ar", "as", "at", "ad", "az"] where plain.hasPrefix(article) {
            let name = plain.dropFirst(article.count)
            // "annisa" has the article, "anfal" does not.
            if name.count >= 3, article == "al" || name.first == article.last || name.hasPrefix(article.dropFirst()) { return String(name) }
        }
        return nil
    }

    /// How many letters differ between `a` and `b`, and between `a` and the start of `b` that is nearest to it.
    private static func distances(_ a: [Character], _ b: [Character]) -> (whole: Int, start: Int) {
        var previous = Array(0...b.count)
        for (i, x) in a.enumerated() {
            var row = [i + 1]
            for (j, y) in b.enumerated() { row.append(min(previous[j + 1] + 1, row[j] + 1, previous[j] + (x == y ? 0 : 1))) }
            previous = row
        }
        return (previous[b.count], previous.min() ?? a.count)
    }

    /// Those of them in Latin letters, for Siri.
    static func latinNames(_ id: Int) -> [String] { (otherNames[id] ?? []).filter { !isArabic($0) } }

    /// Names in use besides the one the app shows, which no spelling rule would find.
    private static let otherNames: [Int: [String]] = [
        1: ["Alhamd", "Hamd", "الحمد"],
        9: ["Baraah", "Baraat", "براءة"],
        17: ["Bani Israel", "Bani Israil", "بنی اسرائیل"],
        20: ["طٰہٰ"],
        36: ["یٰسین", "یاسین"],
        40: ["Al-Mumin", "المؤمن"],
        41: ["Ha Meem Sajdah", "Ha Mim Sajda", "حم السجدہ"],
        47: ["Qital", "القتال"],
        67: ["Tabarak", "تبارک"],
        68: ["Noon", "ن"],
        76: ["Ad-Dahr", "الدھر"],
        94: ["Inshirah", "Alam Nashrah", "الانشراح", "الم نشرح"],
        96: ["Iqra", "اقرا"],
        97: ["Qadar"],
        99: ["Zilzal", "الزلزال"],
        111: ["Lahab", "Abi Lahab", "Tabbat", "اللہب", "لہب", "تبت"],
    ]
}

extension SurahSearch {
    @MainActor private static var loaded: SurahSearch?

    /// Over the surahs of the bundled text; nil until it has loaded.
    @MainActor static var shared: SurahSearch? {
        if loaded == nil, let text = MushafModel.shared.text {
            loaded = SurahSearch(text.chapters.map { ($0.id, $0.name, $0.arabic, $0.meaning) })
        }
        return loaded
    }
}
