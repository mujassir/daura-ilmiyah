import Foundation

/// Finds where words of the Qur'an are from: a line the camera read off a page, or text that was shared with the app.
/// What it is given is never exact, because a camera misreads letters and leaves out words, so it goes by pairs of
/// neighbouring words, and a rare pair says more than a common one.
struct AyahFinder: Sendable {
    /// A place the words fit: the first ayah of a run of ayat that have them, as an index into the Qur'an's ayat.
    struct Match: Equatable, Hashable, Sendable {
        var verse: Int
        var score: Double
    }

    /// Each pair of neighbouring words, with the ayat that have it, in order.
    private let places: [String: [Int32]]
    /// How many different pairs each ayah has.
    private let sizes: [Int]

    /// `ayat`: each ayah's words as they are written, in any script.
    init(ayat: [[String]]) {
        var places: [String: [Int32]] = [:]
        var sizes = Array(repeating: 0, count: ayat.count)
        for (verse, words) in ayat.enumerated() {
            let words = Self.skeleton(words.joined(separator: " "))
            for pair in zip(words, words.dropFirst()) {
                let pair = "\(pair.0) \(pair.1)"
                if places[pair]?.last != Int32(verse) {
                    places[pair, default: []].append(Int32(verse))
                    sizes[verse] += 1
                }
            }
        }
        self.places = places
        self.sizes = sizes
    }

    /// The places that fit, the best first. More than one when the words are in several places, as a repeated ayah is.
    func find(_ text: String, limit: Int = 5) -> [Match] {
        let said = Self.skeleton(text)
        let pairs = Set(zip(said, said.dropFirst()).map { "\($0) \($1)" })
        guard said.count >= 3, pairs.count >= 2 else { return [] }

        var scores: [Int: Double] = [:], hits: [Int: Int] = [:]
        /// The pairs that are in the Qur'an at all.
        var known = 0
        for pair in pairs {
            guard let verses = places[pair] else { continue }
            known += 1
            let weight = 1 / Double(verses.count)
            for verse in verses {
                scores[Int(verse), default: 0] += weight
                hits[Int(verse), default: 0] += 1
            }
        }
        // One common pair, such as "the heavens and the earth", says nothing about where the words are from.
        let counted = scores.keys.filter { hits[$0]! >= 2 || scores[$0]! >= 0.5 }.sorted()

        // A page is a run of ayat. A short ayah in the middle of it may have no pair of its own.
        var found: [Match] = []
        var run: [Int] = []
        func close() {
            guard !run.isEmpty else { return }
            let total = run.reduce(0) { $0 + scores[$1]! }
            let matched = run.reduce(0) { $0 + hits[$1]! }
            let best = run.max { scores[$0]! < scores[$1]! }!
            // Enough of what was read must be there, or it is not the Qur'an, or too badly read to say.
            if matched >= 2, Double(matched) >= 0.3 * Double(pairs.count) {
                // The run starts at its first ayah that is mostly there, not at a neighbour that shares a phrase with it
                // or an ayah the top of the page cuts off.
                var first = run.first { scores[$0]! >= 0.25 * scores[best]! && 2 * hits[$0]! >= sizes[$0] } ?? best
                // One ayah has nearly all of it: the words are that ayah, not the one before that is much like it.
                if 5 * hits[best]! >= 4 * known { first = best }
                found.append(Match(verse: first, score: total))
            }
            run = []
        }
        for verse in counted {
            if let last = run.last, verse - last > 3 { close() }
            run.append(verse)
        }
        close()

        let best = found.map(\.score).max() ?? 0
        return Array(found.filter { $0.score >= best * 0.5 }
            .sorted { $0.score == $1.score ? $0.verse < $1.verse : $0.score > $1.score }
            .prefix(limit))
    }

    /// The words fit one place and no other: the place can be opened without asking.
    static func isClear(_ matches: [Match]) -> Bool {
        guard let first = matches.first else { return false }
        return matches.count == 1 || first.score >= 2 * matches[1].score
    }

    /// Arabic words without vowels, and without the letters that are written in one spelling and left out in another,
    /// so that the Indo-Pak, the Uthmani and the everyday spelling of a word are the same.
    static func skeleton(_ text: String) -> [String] {
        MushafText.normalize(text).split { !$0.isLetter }.compactMap { word in
            let left = word.unicodeScalars.filter { (0x621...0x64A).contains($0.value) && ![0x621, 0x627, 0x648, 0x64A].contains($0.value) }
            return left.isEmpty ? nil : String(String.UnicodeScalarView(left))
        }
    }
}

extension AyahFinder {
    private static var loading: Task<AyahFinder?, Never>?

    /// The finder over the whole Qur'an, made once.
    @MainActor static func load() async -> AyahFinder? {
        if let loading { return await loading.value }
        let task = Task<AyahFinder?, Never> { @MainActor in
            await MushafModel.shared.loadText()
            guard let text = MushafModel.shared.text else { return nil }
            let ayat = text.verseFirst.indices.map { text.verseWords($0) }
            return await Task.detached(priority: .userInitiated) { AyahFinder(ayat: ayat) }.value
        }
        loading = task
        return await task.value
    }
}
