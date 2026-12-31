import Foundation

/// A question in Latin letters, written in Urdu: "walidain ke bare mein ayat" is والدین کے بارے میں آیات.
///
/// The words are from the app's own lessons (tools/roman_urdu.py), so it works on the device. A word spelled in another
/// way is matched by its sound.
enum AskRomanUrdu {
    /// Something typed. nil when a word is not known, or the question is in English.
    static func urdu(_ question: String) -> String? {
        let words = split(question)
        guard !words.isEmpty, words.allSatisfy({ $0.allSatisfy(\.isASCII) }) else { return nil }
        if let translated = topic(words) { return translated }
        guard english.isDisjoint(with: words), words.contains(where: { $0.contains(where: \.isLetter) }) else { return nil }
        // Without one of the small words of Urdu, an English word could be taken for an Urdu one that sounds like it.
        let isUrdu = !particles.isDisjoint(with: words)
        var urdu: [String] = []
        for word in words {
            guard let found = word.allSatisfy(\.isNumber) ? word : known(word) ?? (isUrdu ? near(word) : nil) else { return nil }
            urdu.append(found)
        }
        return urdu.joined(separator: " ")
    }

    /// Something spoken in Urdu. Apple's recogniser writes Urdu in Latin letters, in spellings of its own: "waledain kay
    /// barey main ahadish". A word that is not known stays as it was heard.
    static func heard(_ text: String) -> String {
        let words = split(text)
        let urdu = words.map { word in word.allSatisfy(\.isASCII) && word.contains(where: \.isLetter) ? known(word) ?? near(word) : word }
        guard urdu.filter({ $0 != nil }).count * 2 >= words.count, !words.isEmpty else { return text }
        return zip(urdu, words).map { $0 ?? $1 }.joined(separator: " ")
    }

    private static func split(_ text: String) -> [String] {
        text.lowercased().filter { !"'’ʼ".contains($0) }.split { !$0.isLetter && !$0.isNumber && !$0.unicodeScalars.contains { $0.properties.generalCategory == .nonspacingMark } }.map(String.init)
    }

    // MARK: The words

    private struct Entry { var sound: [Character], urdu: String, count: Int }

    private static let entries: [String: Entry] = {
        guard let url = Bundle.main.url(forResource: "AskRomanUrdu", withExtension: "txt"), let text = try? String(contentsOf: url, encoding: .utf8) else { return [:] }
        var entries: [String: Entry] = [:]
        for line in text.split(separator: "\n") {
            let parts = line.split(separator: "\t")
            if parts.count == 3 { entries[String(parts[0])] = Entry(sound: Array(sound(String(parts[0]))), urdu: String(parts[1]), count: Int(parts[2]) ?? 0) }
        }
        return entries
    }()

    /// The words by their consonants, which are heard more surely than the vowels.
    private static let byFrame = Dictionary(grouping: entries.values) { frame($0.sound) }

    /// As it is spelled in the lessons, or in another way that sounds the same and can only be one word.
    private static func known(_ word: String) -> String? {
        if let entry = entries[word] { return entry.urdu }
        let sound = Array(sound(word))
        let same = Set((byFrame[frame(sound)] ?? []).filter { $0.sound == sound }.map(\.urdu))
        return same.count == 1 ? same.first : nil
    }

    /// The word that sounds most like it; the one used most, when several do.
    private static func near(_ word: String) -> String? {
        let sound = Array(sound(word))
        guard sound.count >= 3 else { return (byFrame[frame(sound)] ?? []).filter { $0.sound == sound }.max { $0.count < $1.count }?.urdu }
        let limit = min(1.5, 0.3 * Double(sound.count))
        let found = (byFrame[frame(sound)] ?? []).map { (entry: $0, distance: distance(sound, $0.sound)) }.filter { $0.distance <= limit }
        return found.min { ($0.distance, -$0.entry.count) < ($1.distance, -$1.entry.count) }?.entry.urdu
    }

    // MARK: Sound

    /// "baray" and "baare" are "bare": long and double letters are written in many ways. S, K, G and C are sh, kh, gh and ch.
    private static func sound(_ word: String) -> String {
        var sound = word
        for (letters, one) in [("sh", "S"), ("kh", "K"), ("gh", "G"), ("ch", "C"), ("ph", "f"), ("aa", "a"), ("ee", "i"), ("oo", "u"), ("ou", "u"), ("au", "o"),
                               ("ay", "e"), ("ey", "e"), ("ei", "e"), ("ai", "e"), ("w", "v")] {
            sound = sound.replacingOccurrences(of: letters, with: one)
        }
        return sound.reduce(into: "") { if $0.last != $1 { $0.append($1) } }
    }

    private static let alike: [Character: Character] = ["S": "s", "K": "k", "q": "k", "G": "g", "x": "k"]
    private static let soft = Set("aeiouhy")

    private static func frame(_ sound: [Character]) -> String {
        sound.reduce(into: "") { frame, letter in
            let letter = alike[letter] ?? letter
            if !soft.contains(letter), frame.last != letter { frame.append(letter) }
        }
    }

    /// How differently two words with the same consonants are said: half for a vowel more, less or changed.
    private static func distance(_ a: [Character], _ b: [Character]) -> Double {
        var row = b.indices.reduce(into: [0.0]) { $0.append($0[$1] + 1) }
        for one in a {
            var last = row[0]
            row[0] += 1 // the first sound of a word is heard well
            for (at, other) in b.enumerated() {
                let change = one == other ? 0 : (alike[one] ?? one) == (alike[other] ?? other) ? ([one, other].contains { "SKG".contains($0) } ? 0.75 : 0.25) : soft.contains(one) && soft.contains(other) ? 0.5 : 2
                let best = min(last + change, row[at + 1] + (soft.contains(one) ? 0.5 : 1), row[at] + (soft.contains(other) ? 0.5 : 1))
                last = row[at + 1]
                row[at + 1] = best
            }
        }
        return row[b.count]
    }

    private static let particles: Set<String> = ["ke", "kay", "ki", "ka", "ko", "mein", "bare", "baare", "barey", "baray", "hai", "hain", "aur", "kya", "se", "kahan", "kaise"]

    // MARK: English

    /// Words that make a question English, though some are also Urdu words in Latin letters.
    private static let english: Set<String> = ["the", "about", "what", "where", "when", "how", "who", "why", "does", "of", "and", "with", "for", "show", "open", "my", "are", "from", "tell", "find", "good"]

    /// "Ayat about patience", which Daura suggests itself, has its Urdu here.
    private static func topic(_ words: [String]) -> String? {
        guard words.count >= 3, words[1] == "about", let topic = topics[words.dropFirst(2).joined(separator: " ")] else { return nil }
        switch words[0] {
        case "ayat", "ayah", "verses", "verse": return "\(topic) کے بارے میں آیات"
        case "hadith", "hadees", "ahadith": return "\(topic) کے بارے میں احادیث"
        default: return nil
        }
    }

    private static let topics = [
        "patience": "صبر", "prayer": "نماز", "parents": "والدین", "paradise": "جنت", "gratitude": "شکر", "good character": "اچھے اخلاق",
        "charity": "صدقہ", "forgiveness": "معافی", "fasting": "روزے", "friendship": "دوستی", "kindness": "حسن سلوک", "kindness to parents": "والدین سے حسن سلوک",
        "knowledge": "علم", "marriage": "نکاح", "death": "موت", "honesty": "سچائی", "hope": "امید", "hardship": "مشکلات", "anger": "غصے",
        "backbiting": "غیبت", "trust in allah": "اللہ پر توکل", "repentance": "توبہ", "neighbours": "پڑوسیوں", "orphans": "یتیموں",
        "the day of judgement": "قیامت کے دن", "zakat": "زکوٰۃ", "hajj": "حج", "sabr": "صبر", "shukr": "شکر", "tawakkul": "توکل",
        "tasbeeh": "تسبیح",
    ]
}
