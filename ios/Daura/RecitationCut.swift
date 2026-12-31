import Foundation

// A part of a reciter's recording of a surah, for a video to share (ShareVideo.swift).
// The same as the Android app's `RecitationCut.kt`: change both.

/// When a reciter says each ayah and word of a surah, in milliseconds of its recording, and where that is.
struct SurahRecitation {
    /// `position`: the word's place in its ayah, from 1.
    struct Word { let position: Int; let from: Double; let to: Double }
    /// `verse`: its place in the Qur'an. `end`: when it is over for somebody who hears only this ayah, before a teacher's pause.
    struct Verse { let verse: Int; let from: Double; let to: Double; let end: Double; let words: [Word] }

    let url: URL
    /// In the order they are said.
    let verses: [Verse]
}

/// Ayat that follow each other, as a reciter says them in one go. `from` and `to`: milliseconds of the surah's recording.
struct RecitationPassage {
    let from: Double
    let to: Double
    let verses: [SurahRecitation.Verse]
    var seconds: Double { (to - from) / 1000 }

    /// A word may begin a little before its ayah, or ring on a little after it, in milliseconds.
    private static let early = 200.0, late = 400.0

    /// `count` ayat from `verse` on, all of them whole. nil: the recording does not have them one after another.
    init?(_ all: [SurahRecitation.Verse], verse: Int, count: Int) {
        guard count > 0, let first = all.firstIndex(where: { $0.verse == verse }), first + count <= all.count else { return nil }
        let last = first + count - 1
        verses = Array(all[first...last])
        guard verses.enumerated().allSatisfy({ $1.verse == verse + $0 }) else { return nil }
        // Nothing of the ayah before is heard, nor of the one after.
        let begin = verses[0].from, word = verses[0].words.first?.from ?? begin
        from = min(begin, max(word, begin - Self.early, first > 0 ? all[first - 1].to : 0))
        let said = all[last].end
        to = said < all[last].to ? said : max(said, min(said + Self.late, last + 1 < all.count ? all[last + 1].from : .infinity))
        if to <= from { return nil }
    }

    /// A dua from the Qur'an: only its own words, as one piece, also where they are of several ayat. Its words are counted from 1
    /// through all of it. `ayat`: the ayat it is of and how many words each has. nil: the reciter's times do not tell when they are said.
    init?(_ all: [SurahRecitation.Verse], ayat: [(verse: Int, words: Int)], from fromWord: Int, to toWord: Int) {
        guard let first = ayat.first?.verse, let last = ayat.last?.verse,
              let start = all.first(where: { $0.verse == first })?.words.first(where: { $0.position == fromWord })?.from,
              let ending = all.first(where: { $0.verse == last }),
              // A reciter may say words twice: the first time after the start is the one.
              let word = ending.words.first(where: { $0.position == toWord && $0.to > start }) else { return nil }
        // The last word of an ayah rings on after its time is said to be over.
        let rings = toWord == ending.words.map(\.position).max()
        let end = rings ? max(word.to, min(ending.to, word.to + 700)) : word.to
        var before = 1 - fromWord, words: [SurahRecitation.Word] = []
        for ayah in ayat {
            for word in all.first(where: { $0.verse == ayah.verse })?.words ?? [] where word.from >= start && word.from < end {
                words.append(.init(position: before + word.position, from: word.from, to: word.to))
            }
            before += ayah.words
        }
        (from, to) = (start, end)
        verses = [.init(verse: first, from: start, to: end, end: end, words: words)]
    }

    /// How many ayat from `verse` on may be asked for: as many as take `seconds`, but always the first, however long it is.
    static func most(_ all: [SurahRecitation.Verse], verse: Int, limit: Int, seconds: Double) -> Int {
        (2...limit).prefix { RecitationPassage(all, verse: verse, count: $0).map { $0.seconds <= seconds } ?? false }.last ?? 1
    }
}

/// Whole frames of an MP3 with one bit rate. `start`: the moment the first begins, in milliseconds.
struct MP3Part {
    let bytes: [UInt8]
    let start: Double

    /// What a frame's header says. `kind`: all but what may differ from frame to frame. `rate`: bits in a millisecond.
    private struct Frame { let kind: UInt32, rate: Int, size: Int }

    /// Before the moment asked for, in milliseconds: a frame needs what is kept in the ones before it.
    private static let earlier = 300.0, later = 150.0
    private static let head = 4096

    /// The part from `from` to `to` and a little more. nil when it cannot be told where that is, or `read` cannot give a part.
    static func cut(from: Double, to: Double, read: (_ at: Int, _ count: Int) async throws -> [UInt8]?) async throws -> MP3Part? {
        var sound = 0
        guard var head = try await read(0, Self.head) else { return nil }
        while head.count > 10, head.starts(with: Array("ID3".utf8)) {
            sound += 10 + head[6...9].reduce(0) { $0 << 7 | Int($1 & 0x7F) }
            guard let next = try await read(sound, Self.head) else { return nil }
            head = next
        }
        guard let at = begin(head), let first = frame(head, at) else { return nil }
        sound += at
        // A table of a variable rate; "Info" is the same table for a constant one, in a frame without sound.
        // The frame with the table can have a rate of its own, and is then before the first of those that follow each other.
        func has(_ name: String, _ part: ArraySlice<UInt8>) -> Bool { String(decoding: part.map { $0 < 0x80 ? $0 : 0x20 }, as: UTF8.self).contains(name) }
        let end = min(at + 190, head.count)
        if has("Xing", head[..<end]) || has("VBRI", head[..<end]) { return nil }
        if has("Info", head[at..<end]) { sound += first.size }
        let start = sound + Int(max(from - earlier, 0) * Double(first.rate) / 8)
        let stop = sound + Int((to + later) * Double(first.rate) / 8)
        guard let part = try await read(start, stop - start), let whole = begin(part, like: first.kind) else { return nil }
        // A file that keeps no table can still change its rate: then the place is wrong.
        var next = whole
        while let one = frame(part, next) {
            if one.kind != first.kind { return nil }
            next += one.size
        }
        func moment(_ at: Int) -> Double { Double(start + at - sound) * 8 / Double(first.rate) }
        // Only a tag at the end of the file may come before all of it was there.
        if next + 4 <= part.count, moment(next) < to - earlier { return nil }
        return MP3Part(bytes: Array(part[whole..<min(next, part.count)]), start: moment(whole))
    }

    /// Where the first frame begins: one that others follow.
    private static func begin(_ bytes: [UInt8], like kind: UInt32? = nil) -> Int? {
        guard bytes.count >= 4 else { return nil }
        return (0...bytes.count - 4).first { at in
            var next = at, like = kind
            for number in 1...3 {
                // Past the end of the bytes, after one at least.
                guard let one = frame(bytes, next) else { return number > 1 && next + 4 > bytes.count }
                if let like, one.kind != like { return false }
                like = one.kind
                next += one.size
            }
            return true
        }
    }

    private static let rates1 = [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320]
    private static let rates2 = [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160]

    /// The header of a frame of layer 3 there; nil if there is none.
    private static func frame(_ bytes: [UInt8], _ at: Int) -> Frame? {
        guard at + 4 <= bytes.count else { return nil }
        let header = bytes[at..<at + 4].reduce(UInt32(0)) { $0 << 8 | UInt32($1) }
        let version = header >> 19 & 3, rate = Int(header >> 12 & 15), samples = Int(header >> 10 & 3)
        guard header >> 21 == 0x7FF, version != 1, header >> 17 & 3 == 1, rate != 0, rate != 15, samples != 3 else { return nil }
        let kilobits = (version == 3 ? rates1 : rates2)[rate]
        let hertz = [44_100, 48_000, 32_000][samples] / (version == 3 ? 1 : version == 2 ? 2 : 4)
        let size = (version == 3 ? 144_000 : 72_000) * kilobits / hertz + Int(header >> 9 & 1)
        // Without the padding, and how two channels are kept together.
        return Frame(kind: header & 0xFFFE_FC00, rate: kilobits, size: size)
    }
}

/// Takes a part of a surah's recording. A surah can be more than a hundred megabytes and a video needs a minute of it: where the
/// recording has one bit rate, as most do, the place of any moment is known and only that part is fetched.
enum RecitationCut {
    /// `from` and `to` in milliseconds. A little more than that is in the file, which begins at the second `start` of the surah.
    /// What had to be fetched is in `folder`.
    static func part(_ url: URL, from: Double, to: Double, in folder: URL, progress: @escaping @MainActor (Double) -> Void) async throws -> (file: URL, start: Double) {
        let part = try await MP3Part.cut(from: from, to: to) { at, count in
            try url.isFileURL ? read(url, at, count) : await fetch(url, at, count)
        }
        let file = folder.appendingPathComponent("recitation.mp3")
        if let part {
            try Data(part.bytes).write(to: file)
            return (file, part.start / 1000)
        }
        // Its bit rate changes: the place is only known by reading all of it.
        if url.isFileURL { return (url, 0) }
        let (whole, response) = try await URLSession.shared.download(for: URLRequest(url: url), delegate: Watch(progress))
        try FileManager.default.moveItem(at: whole, to: file)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return (file, 0)
    }

    /// Tells how far a download is. Unlike `Download.file`, one that is watched by this ends with the task that asked for it.
    private final class Watch: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
        private let progress: @MainActor (Double) -> Void
        private var observation: NSKeyValueObservation?

        init(_ progress: @escaping @MainActor (Double) -> Void) { self.progress = progress }

        func urlSession(_ session: URLSession, didCreateTask task: URLSessionTask) {
            observation = task.progress.observe(\.fractionCompleted) { [progress] now, _ in
                let value = now.fractionCompleted
                Task { @MainActor in progress(value) }
            }
        }
    }

    private static func read(_ url: URL, _ at: Int, _ count: Int) throws -> [UInt8] {
        let file = try FileHandle(forReadingFrom: url)
        defer { try? file.close() }
        try file.seek(toOffset: UInt64(at))
        return [UInt8](try file.read(upToCount: count) ?? Data())
    }

    /// nil: the server only gives the whole file.
    private static func fetch(_ url: URL, _ at: Int, _ count: Int) async throws -> [UInt8]? {
        var request = URLRequest(url: url, timeoutInterval: 30)
        request.setValue("bytes=\(at)-\(at + count - 1)", forHTTPHeaderField: "Range")
        // The answer is looked at before the rest comes, which could be all of a long surah.
        let (bytes, response) = try await URLSession.shared.bytes(for: request)
        switch (response as? HTTPURLResponse)?.statusCode {
        case 206:
            var part: [UInt8] = []
            part.reserveCapacity(count)
            for try await byte in bytes { part.append(byte) }
            return part
        case 200:
            bytes.task.cancel()
            return nil
        default:
            throw URLError(.badServerResponse)
        }
    }
}
