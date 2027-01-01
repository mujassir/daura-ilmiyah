import AVFoundation
import SwiftUI

// The card of an ayah, or of a dua from the Qur'an, as a video, with the reciter's voice (docs/share-preview.md). The preview it is made in is SharePreview.swift.
// The same as the Android app's `ShareVideo.kt`: change both.

// MARK: - The words and when they are said

/// An ayah in one spelling. `words`: where the letters of each word are in `text`, counted in unicode scalars; empty for one that is not drawn.
struct SpelledAyah {
    let text: String
    let words: [Range<Int>]

    init(_ all: [String]) {
        var text = "", length = 0, words: [Range<Int>] = []
        for word in all {
            guard !word.isEmpty else { words.append(0..<0); continue }
            if length > 0 { text += " "; length += 1 }
            let start = length
            text += word
            length += word.unicodeScalars.count
            words.append(start..<length)
        }
        self.text = text
        self.words = words
    }

    /// The letters of the word that the reciters' times call `position`, from 1.
    func letters(_ position: Int, _ spelling: Spelling, surah: Int, ayah: Int) -> Range<Int>? {
        let word = spelling.word(position, surah: surah, ayah: ayah)
        return words.indices.contains(word - 1) && !words[word - 1].isEmpty ? words[word - 1] : nil
    }

    /// The reciters say بعد ما in 2:181, 8:6 and 13:37 as one word, which is two in the Indo-Pak and Uthmani texts. In 37:130 they
    /// say إل ياسين as two, which is one in the Indo-Pak text.
    enum Spelling {
        case indopak, uthmani, madinah

        func word(_ position: Int, surah: Int, ayah: Int) -> Int {
            let split = switch (surah, ayah) {
            case (2, 181): 3
            case (8, 6): 4
            case (13, 37): 8
            default: Int.max
            }
            if self != .madinah, position > split { return position + 1 }
            if self == .indopak, surah == 37, ayah == 130, position == 4 { return 3 }
            return position
        }
    }
}

/// When each ayah and each word shows. Times are in seconds, from the start of the video.
struct ShareVideoPlan {
    /// `words`: from when on, counted from the start of its page, and which word is said then, as the reciter's times count it. 0: none; `meaning`: the translation is read aloud.
    struct Page { let verse: Int; let seconds: Double; let words: [(from: Double, word: Int)] }

    let pages: [Page]
    let seconds: Double

    /// Quiet before and after the recitation, so that no player cuts into it.
    static let lead = 0.3, tail = 0.7
    /// How long a video of several ayat may be, with the translation where that is read aloud, and how many they may be. One is never too long.
    static let mostSeconds = 60.0
    static let mostAyat = 10

    /// Quiet before and after a translation that is read aloud.
    static let pause = 0.5
    /// In place of a word: the translation. Its recordings do not tell when each word is said, so all of it is marked.
    static let meaning = -1

    /// `meanings`: how many seconds the translation of each ayah is read aloud after it; empty for none.
    init(_ passage: RecitationPassage, meanings: [Double] = []) {
        let last = passage.verses.count - 1
        pages = zip(passage.verses, passage.stretches).enumerated().map { index, one in
            let (verse, stretch) = one, start = index == 0 ? Self.lead : 0
            let end = start + (stretch.to - stretch.from) / 1000
            var length = index == last ? end + Self.tail : end
            if meanings.indices.contains(index) { length += Self.pause + meanings[index] + (index == last ? 0 : Self.pause) }
            var words: [(from: Double, word: Int)] = []
            // In the order they are said: a reciter may go back to say some again.
            for word in verse.words.sorted(by: { $0.from < $1.from }) where words.last?.word != word.position {
                words.append((max(start + (word.from - stretch.from) / 1000, 0), word.position))
            }
            if !words.isEmpty { words.append((end, 0)) }
            if meanings.indices.contains(index) {
                let start = end + Self.pause
                words += [(start, Self.meaning), (start + meanings[index], 0)]
            }
            return Page(verse: verse.verse, seconds: length, words: words.filter { $0.from < length })
        }
        seconds = pages.map(\.seconds).reduce(0, +)
    }

    /// How many of these ayat a video has time for, from the first on. `meanings`: as above, or as many as are known.
    static func most(_ passages: [RecitationPassage], meanings: [Double]?) -> Int {
        let fitting = passages.prefix { passage in
            guard let meanings else { return ShareVideoPlan(passage).seconds <= mostSeconds }
            let count = passage.verses.count
            return meanings.count >= count && ShareVideoPlan(passage, meanings: Array(meanings.prefix(count))).seconds <= mostSeconds
        }
        return max(fitting.count, 1)
    }
}

extension RecitationPassage {
    /// Where each of its ayat begins and ends in the recording. Together they are all of it.
    var stretches: [(from: Double, to: Double)] {
        let starts = verses.indices.map { index in
            index == 0 ? from : max(verses[index - 1].to, min(verses[index].from, verses[index].words.first?.from ?? .infinity))
        } + [to]
        return verses.indices.map { (starts[$0], starts[$0 + 1]) }
    }

    /// Which of its ayat is heard at a moment of the recording, and which word of it; 0 before the first.
    func place(at moment: Double) -> (page: Int, word: Int) {
        let page = stretches.lastIndex { $0.from <= moment } ?? 0
        let word = verses[page].words.filter { $0.from <= moment }.max { $0.from < $1.from }
        return (page, word?.position ?? 0)
    }

    /// The same while one ayah is heard alone. Its end is the moment the next one begins, and a player stops at it or a little after.
    func place(at moment: Double, in page: Int) -> (page: Int, word: Int) {
        let stretch = stretches[page]
        return place(at: max(stretch.from, min(moment, stretch.to - 1)))
    }
}

// MARK: - The recitation

extension SurahRecitation {
    /// The download if there is one, otherwise from the internet.
    @MainActor static func load(_ reciter: Int, _ surah: Int, text: MushafText) async throws -> SurahRecitation {
        let store = RecitationStore.shared, local = store.localAudio(reciter, surah)
        var data = local == nil ? nil : store.localTimings(reciter, surah)
        if data == nil { data = try await RecitationTimes.load(reciter, surah) }
        guard let data, let file = try JSONDecoder().decode(MushafAudio.Response.self, from: data).audio_files.first,
              let url = local ?? URL(string: file.audio_url) else { throw CocoaError(.fileReadCorruptFile) }
        let verses = file.verse_timings.compactMap { timing -> Verse? in
            let parts = timing.verse_key.split(separator: ":").compactMap { Int($0) }
            guard parts.count == 2, let verse = text.verseIndex(surah: parts[0], ayah: parts[1]) else { return nil }
            let words = (timing.segments ?? []).compactMap { $0.count >= 3 && $0[0] >= 1 ? Word(position: Int($0[0]), from: $0[1], to: $0[2]) : nil }
            // The Muallim recording has a pause for the student after each ayah (see `MushafAudio.end`).
            var end = timing.timestamp_to
            if reciter == 12, let last = words.last, end - last.to > 1500,
               SpelledAyah.Spelling.indopak.word(last.position, surah: parts[0], ayah: parts[1]) == text.verseWords(verse).count - 1 { end = last.to + 900 }
            return Verse(verse: verse, from: timing.timestamp_from, to: timing.timestamp_to, end: end, words: words)
        }
        return SurahRecitation(url: url, verses: verses.sorted { $0.from < $1.from })
    }
}

// MARK: - Making it

/// Makes the videos, on this device.
@MainActor
enum ShareVideoMaker {
    /// One ayah of the video, or its dua: its card, and the letters of the word that the reciter's times call by a number.
    struct Card {
        let content: ShareCardContent
        let letters: (Int) -> Range<Int>?
    }

    /// How much of the work the sound is.
    private static let sound = 0.2

    /// `cards`: for each ayah of the passage, or one for a dua. `meanings`: a recording to hear after each of them; empty for none. The video is in a folder of its own. Cancelling stops it and leaves no file.
    static func file(_ cards: [Card], look: ShareLook, recitation: URL, passage: RecitationPassage, meanings: [URL] = [], progress: @escaping @MainActor (Double) -> Void) async throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("share-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        // A phone that goes to sleep stops the video being made.
        UIApplication.shared.isIdleTimerDisabled = true
        defer { UIApplication.shared.isIdleTimerDisabled = false }
        do {
            let part = try await RecitationCut.part(recitation, from: passage.from, to: passage.to, in: folder) { progress($0 * sound) }
            let voice = folder.appendingPathComponent("voice.m4a"), silent = folder.appendingPathComponent("picture.mp4")
            let rate = try AVAudioFile(forReading: part.file).processingFormat.sampleRate
            var read: [[Float]] = []
            for (index, url) in meanings.enumerated() { read.append(try await samples(url, rate: rate, in: folder, name: "meaning-\(index).mp3")) }
            // Without a translation the recitation is one piece from the first ayah to the last, as it was recorded.
            let stretches = read.isEmpty ? [(from: passage.from, to: passage.to)] : passage.stretches
            try await write(part.file, stretches.map { ($0.from / 1000 - part.start, ($0.to - $0.from) / 1000) }, meanings: read, to: voice)
            progress(sound)

            let plan = ShareVideoPlan(passage, meanings: read.map { Double($0.count) / rate })
            // As many pictures a second as the clip behind it has, and fewer where only the words change.
            let clip = look.style == .plain ? nil : look.moving
            let writer = try QaidaVideoWriter(to: silent, size: look.shape.size, bits: clip == nil ? 1_500_000 : 3_000_000, rate: clip == nil ? 15 : 24)
            var ground: QaidaVideoWriter.Ground?
            var done = 0.0
            for (page, card) in zip(plan.pages, cards) {
                // The words keep their size while they are marked.
                guard let fit = ShareCard.fit(card.content, look) else { throw CocoaError(.fileWriteUnknown) }
                if let clip, let (area, subject) = ShareCard.space(look, fit: fit) {
                    // The clip runs on from card to card. All of them have the same cut, as only the height of a panel's photo changes.
                    // A video is never made without the clip that was chosen: it waits for it.
                    if let missing = clip.fetched(for: area.size) { try await ShareClips.shared.get(missing) }
                    try Task.checkCancellation()
                    guard let url = clip.clip(for: area.size) else { throw CocoaError(.fileNoSuchFile) }
                    let last = ground?.loop
                    guard let loop = await last?.url == url ? last : QaidaClipLoop(url) else { throw CocoaError(.fileReadCorruptFile) }
                    ground = .init(loop: loop, area: area, place: clip.place(loop.size, in: area.size, subject: subject).offsetBy(dx: area.minX, dy: area.minY))
                }
                let words = [(from: 0.0, word: 0)] + (look.marksWords ? page.words : [])
                for (index, word) in words.enumerated() {
                    let seconds = (index + 1 < words.count ? words[index + 1].from : page.seconds) - word.from
                    if seconds <= 0 { continue }
                    try Task.checkCancellation()
                    try await writer.add(slide(card.content, look, fit: fit, marked: word.word > 0 ? card.letters(word.word) : nil, marksMeaning: word.word == ShareVideoPlan.meaning, isClear: ground != nil), seconds: seconds, ground: ground)
                    done += seconds
                    progress(sound + (1 - sound) * 0.95 * done / plan.seconds)
                }
            }
            try await writer.finish()
            try Task.checkCancellation()
            let url = folder.appendingPathComponent("Daura.mp4")
            try await QaidaVideoExporter.join(picture: silent, voice: voice, to: url)
            try Task.checkCancellation()
            for file in try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil) where file.lastPathComponent != url.lastPathComponent {
                try? FileManager.default.removeItem(at: file)
            }
            progress(1)
            return url
        } catch {
            try? FileManager.default.removeItem(at: folder)
            throw error
        }
    }

    private static func slide(_ content: ShareCardContent, _ look: ShareLook, fit: ShareFit, marked: Range<Int>?, marksMeaning: Bool, isClear: Bool) throws -> CGImage {
        let renderer = ImageRenderer(content: ShareCard(content: content, look: look, fit: fit, marked: marked, marksMeaning: marksMeaning, motion: isClear ? .clear : .still))
        renderer.scale = QaidaVideoExporter.scale
        renderer.isOpaque = !isClear
        guard let image = renderer.cgImage else { throw CocoaError(.fileWriteUnknown) }
        return image
    }

    /// How many seconds a recording may be shorter than its times say: the end of a file.
    private nonisolated static let missing = 0.5

    /// A whole recording, as one channel at another sample rate. It is downloaded if it is not on this device.
    private nonisolated static func samples(_ source: URL, rate: Double, in folder: URL, name: String) async throws -> [Float] {
        var url = source
        if !source.isFileURL {
            let (file, response) = try await URLSession.shared.download(from: source)
            url = folder.appendingPathComponent(name)
            try FileManager.default.moveItem(at: file, to: url)
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        }
        let file = try AVAudioFile(forReading: url)
        guard let format = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: rate, channels: 1, interleaved: false),
              let converter = AVAudioConverter(from: file.processingFormat, to: format),
              let read = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: 16_384),
              let made = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 32_768) else { throw CocoaError(.fileReadCorruptFile) }
        converter.downmix = true
        var all: [Float] = []
        while true {
            try Task.checkCancellation()
            var problem: NSError?
            let state = converter.convert(to: made, error: &problem) { _, status in
                guard file.framePosition < file.length, (try? file.read(into: read)) != nil, read.frameLength > 0 else { status.pointee = .endOfStream; return nil }
                status.pointee = .haveData
                return read
            }
            if let problem { throw problem }
            if let sound = made.floatChannelData?[0] { all.append(contentsOf: UnsafeBufferPointer(start: sound, count: Int(made.frameLength))) }
            if state == .endOfStream || state == .error || made.frameLength == 0 { break }
        }
        guard !all.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
        return all
    }

    /// The recitation as mono AAC at its own sample rate, with the quiet before and after it. It is read and written a piece at a time.
    /// `stretches`: its parts, in seconds of the file. `meanings`: what is heard after each of them; empty for none.
    private nonisolated static func write(_ source: URL, _ stretches: [(from: Double, seconds: Double)], meanings: [[Float]], to url: URL) async throws {
        let file = try AVAudioFile(forReading: source)
        let rate = file.processingFormat.sampleRate, channels = Int(file.processingFormat.channelCount)
        let bits = rate >= 44_100 ? 128_000 : rate >= 32_000 ? 96_000 : 48_000
        let made = try AVAudioFile(forWriting: url, settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: rate, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: bits],
                                   commonFormat: .pcmFormatFloat32, interleaved: false)
        let size = 32_768

        func buffer(_ format: AVAudioFormat) throws -> AVAudioPCMBuffer {
            guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(size)) else { throw CocoaError(.fileWriteUnknown) }
            return buffer
        }
        let mono = try buffer(made.processingFormat), read = try buffer(file.processingFormat)
        guard let samples = mono.floatChannelData?[0] else { throw CocoaError(.fileWriteUnknown) }

        /// Writes `count` samples, of which `sample` gives each.
        func add(_ count: Int, _ sample: (Int) -> Float) throws {
            var done = 0
            while done < count {
                let part = min(count - done, size)
                for index in 0..<part { samples[index] = sample(done + index) }
                mono.frameLength = AVAudioFrameCount(part)
                try made.write(from: mono)
                done += part
            }
        }
        func quiet(_ seconds: Double) throws { try add(Int(seconds * rate)) { _ in 0 } }

        try quiet(ShareVideoPlan.lead)
        for (number, stretch) in stretches.enumerated() {
            let first = AVAudioFramePosition((max(stretch.from, 0) * rate).rounded()), wanted = Int((stretch.seconds * rate).rounded())
            let count = min(wanted, Int(file.length - first))
            // A recitation that is not all there is not sent: it would stop in the middle of an ayah.
            guard Double(wanted - count) <= missing * rate, count > 0 else { throw CocoaError(.fileReadCorruptFile) }
            file.framePosition = first
            // It comes up and goes down within a hundredth of a second, so that it does not click where it was cut.
            let edge = max(1, min(Int(rate / 100), count / 2))
            var done = 0
            while done < count {
                try Task.checkCancellation()
                try file.read(into: read, frameCount: AVAudioFrameCount(min(size, count - done)))
                let part = Int(read.frameLength)
                guard part > 0, let sound = read.floatChannelData else { throw CocoaError(.fileReadCorruptFile) }
                for index in 0..<part {
                    var sample: Float = 0
                    for channel in 0..<channels { sample += sound[channel][index] }
                    let near = min(done + index, count - 1 - done - index)
                    samples[index] = sample / Float(channels) * (near < edge ? Float(near) / Float(edge) : 1)
                }
                mono.frameLength = AVAudioFrameCount(part)
                try made.write(from: mono)
                done += part
            }
            try quiet(Double(wanted - count) / rate)
            if meanings.indices.contains(number) {
                let meaning = meanings[number]
                try quiet(ShareVideoPlan.pause)
                try add(meaning.count) { meaning[$0] }
                if number < stretches.count - 1 { try quiet(ShareVideoPlan.pause) }
            }
        }
        try quiet(ShareVideoPlan.tail)
    }
}

// MARK: - In the preview

extension SharePiece {
    /// A reciter says it, so that it can be a video.
    var isRecited: Bool { verse != nil || quran != nil }

    /// When a reciter says it, with `count` ayat for an ayah. nil: the recording does not have it, or its times do not tell.
    @MainActor func passage(_ recitation: SurahRecitation, count: Int, text: MushafText) -> RecitationPassage? {
        if let verse { return RecitationPassage(recitation.verses, verse: verse, count: count) }
        guard let quran, let first = text.verseIndex(surah: quran.s, ayah: quran.from[0]), let last = text.verseIndex(surah: quran.s, ayah: quran.to[0]) else { return nil }
        // Without the sign that ends an ayah. None of the ayat whose words are counted in two ways (see `SpelledAyah.Spelling`) is in a dua.
        return RecitationPassage(recitation.verses, ayat: (first...last).map { ($0, text.verseWords($0).count - 1) }, from: quran.from[1], to: quran.to[1])
    }
}

/// The video of the preview: whose voice it has, how far it is made, and hearing its sound without making it.
@Observable @MainActor
final class ShareFilm {
    /// What a video was made of: while none of it changes it is not made again.
    struct Order: Equatable {
        let cards: [ShareCardContent]
        let look: ShareLook
        let reciter: Int
        /// Who reads the translation aloud after each ayah.
        let voice: TranslationVoice?
    }

    /// A video is made of it, and not a picture.
    var isOn = false { didSet { stop() } }
    /// How many ayat were asked for.
    var wanted = 1 { didSet { stop() } }
    /// nil until it is here.
    private(set) var recitation: SurahRecitation?
    private(set) var isFailed = false
    /// It failed as the recording is here, but its times do not tell where the words are.
    private(set) var isMissing = false
    /// How many ayat there is time for, with the translation where that is read aloud.
    private(set) var most = 1
    /// The same for the recitation alone.
    @ObservationIgnored private var longest = 1
    /// From 0 to 1, while it is made.
    private(set) var progress: Double?
    /// While its sound is heard: which card, and which word of it is said, as the reciter's times count it. 0: none; `ShareVideoPlan.meaning`: the translation.
    private(set) var place: (page: Int, word: Int)?
    /// How many seconds the video will take; nil until it is known.
    private(set) var length: Double?
    /// How long the translations read aloud are.
    @ObservationIgnored private var lengths: [URL: Double] = [:]
    /// Waits for the sound to come.
    private(set) var isLoading = false

    var count: Int { min(wanted, most) }

    /// Whose recitation it is.
    @ObservationIgnored private var heard = 0
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var players: [AVPlayer] = []
    @ObservationIgnored private var made: (order: Order, url: URL)?
    /// Another app may still be reading the last one.
    @ObservationIgnored private var isSent = false

    /// Finds when the reciter says it, and how many ayat after it there is time for.
    func listen(_ piece: SharePiece, reciter: Int, text: MushafText) async {
        if recitation != nil, heard == reciter { return }
        recitation = nil
        isFailed = false
        isMissing = false
        guard let surah = piece.quran?.s ?? piece.verse.map({ text.verseSurah[$0] }) else { return }
        let found = try? await SurahRecitation.load(reciter, surah, text: text)
        guard !Task.isCancelled else { return }
        // A reciter's recording may not have the ayah, or not say when its words are said.
        guard let found, piece.passage(found, count: 1, text: text) != nil else { (isFailed, isMissing) = (true, found != nil); return }
        longest = piece.verse.map { RecitationPassage.most(found.verses, verse: $0, limit: ShareVideoPlan.mostAyat, seconds: ShareVideoPlan.mostSeconds) } ?? 1
        most = longest
        recitation = found
        heard = reciter
    }

    /// Makes the video, unless it is there already, and hands it on.
    func make(_ order: Order, of piece: SharePiece, text: MushafText, cards: [ShareVideoMaker.Card], then: @escaping @MainActor (URL) async -> Void, failed: @escaping @MainActor () -> Void) {
        stop()
        if let made, made.order == order, FileManager.default.fileExists(atPath: made.url.path) {
            work = Task { await then(made.url) }
            return
        }
        forget()
        guard let recitation, let passage = piece.passage(recitation, count: cards.count, text: text) else { return failed() }
        let meanings = Self.meanings(passage, order.voice, text)
        progress = 0
        work = Task { [weak self] in
            do {
                let url = try await ShareVideoMaker.file(cards, look: order.look, recitation: recitation.url, passage: passage, meanings: meanings) { [weak self] done in
                    // Once it was stopped it has nothing more to say.
                    if self?.progress != nil, !Task.isCancelled { self?.progress = done }
                }
                guard let self, !Task.isCancelled else { return Self.remove(url) }
                progress = nil
                made = (order, url)
                isSent = false
                await then(url)
            } catch {
                guard let self, !Task.isCancelled else { return }
                progress = nil
                failed()
            }
        }
    }

    /// Where the translation of each ayah is read aloud.
    private static func meanings(_ passage: RecitationPassage, _ voice: TranslationVoice?, _ text: MushafText) -> [URL] {
        guard let voice else { return [] }
        return passage.verses.map { one in
            let surah = text.verseSurah[one.verse], ayah = text.verseAyah[one.verse]
            return RecitationStore.shared.localClip(voice.id, surah, ayah) ?? voice.url(surah: surah, ayah: ayah)
        }
    }

    /// Finds how long the video will be, before it is made, and how many ayat there is time for.
    func measure(_ piece: SharePiece, voice: TranslationVoice?, text: MushafText) async {
        length = nil
        guard let recitation else { return }
        let passages = (1...longest).compactMap { piece.passage(recitation, count: $0, text: text) }
        guard let all = passages.last else { return }
        let meanings = Self.meanings(all, voice, text)
        let missing = meanings.filter { lengths[$0] == nil }
        await withTaskGroup(of: (URL, Double?).self) { group in
            for url in missing { group.addTask { (url, try? await AVURLAsset(url: url).load(.duration).seconds) } }
            for await (url, seconds) in group { if let seconds, seconds.isFinite { lengths[url] = seconds } }
        }
        guard !Task.isCancelled else { return }
        // Up to the first that could not be reached: from there on the length is not known.
        let found = Array(meanings.map { lengths[$0] }.prefix { $0 != nil }.compactMap(\.self))
        let most = ShareVideoPlan.most(passages, meanings: voice == nil ? nil : found)
        if self.most != most { self.most = most }
        guard passages.indices.contains(count - 1), voice == nil || found.count >= count else { return }
        length = ShareVideoPlan(passages[count - 1], meanings: Array(found.prefix(count))).seconds
    }

    /// Only the sound: the reciter and, with a `voice`, the translation after each ayah. No video is made for it.
    func play(_ piece: SharePiece, voice: TranslationVoice?, text: MushafText, failed: @escaping @MainActor () -> Void) {
        stop()
        guard let recitation, let passage = piece.passage(recitation, count: count, text: text) else { return failed() }
        MushafAudio.shared.pause()
        ArabicPlayer.shared.stop()
        Praise.shared.stop()
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        try? AVAudioSession.sharedInstance().setActive(true)
        let meanings = Self.meanings(passage, voice, text)
        let stretches = meanings.isEmpty ? [(from: passage.from, to: passage.to)] : passage.stretches
        place = (0, 0)
        isLoading = true
        work = Task { [weak self] in
            do {
                let reciter = AVPlayer(url: recitation.url)
                for (index, stretch) in stretches.enumerated() {
                    // It is fetched while the ayah is heard.
                    let meaning = meanings.isEmpty ? nil : AVPlayer(url: meanings[index])
                    self?.players = [reciter, meaning].compactMap(\.self)
                    try await self?.hear(reciter, from: stretch.from, to: stretch.to) { [weak self] moment in
                        let now = meanings.isEmpty ? passage.place(at: min(moment, passage.to - 1)) : passage.place(at: moment, in: index)
                        if let place = self?.place, place != now { self?.place = now }
                    }
                    guard let meaning else { continue }
                    self?.place = (index, 0)
                    try await Task.sleep(for: .seconds(ShareVideoPlan.pause))
                    try await self?.hear(meaning) { [weak self] _ in
                        if self?.place?.word != ShareVideoPlan.meaning { self?.place = (index, ShareVideoPlan.meaning) }
                    }
                    self?.place = (index, 0)
                    if index < stretches.count - 1 { try await Task.sleep(for: .seconds(ShareVideoPlan.pause)) }
                }
                if !Task.isCancelled { self?.stop() }
            } catch {
                guard let self, !Task.isCancelled else { return }
                stop()
                if !(error is CancellationError) { failed() }
            }
        }
    }

    /// Returns when it was heard, from one moment to another in milliseconds, or all of it.
    private func hear(_ player: AVPlayer, from: Double = 0, to: Double? = nil, follow: (Double) -> Void = { _ in }) async throws {
        guard let item = player.currentItem else { return }
        let ended = Ended(item)
        func time(_ ms: Double) -> CMTime { CMTime(seconds: ms / 1000, preferredTimescale: 1000) }
        if let to { item.forwardPlaybackEndTime = time(to) }
        if from > 0 { await player.seek(to: time(from), toleranceBefore: .zero, toleranceAfter: .zero) }
        try Task.checkCancellation()
        player.play()
        var waited = 0.0, still = 0.0
        while !ended.isSo {
            try await Task.sleep(for: .milliseconds(40))
            if item.status == .failed { throw item.error ?? URLError(.cannotLoadFromNetwork) }
            let isWaiting = player.timeControlStatus == .waitingToPlayAtSpecifiedRate
            if isLoading != isWaiting { isLoading = isWaiting }
            waited = isWaiting ? waited + 0.04 : 0
            if waited > 30 { throw URLError(.timedOut) }
            // A call or another app took the sound, or the headphones were pulled out.
            still = player.timeControlStatus == .paused ? still + 0.04 : 0
            if still > 0.5 { throw CancellationError() }
            if !isWaiting { follow(player.currentTime().seconds * 1000) }
        }
    }

    /// Whether an item was played to its end.
    @MainActor private final class Ended {
        private(set) var isSo = false
        private var watch: NSObjectProtocol?

        init(_ item: AVPlayerItem) {
            watch = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.isSo = true }
            }
        }
        deinit { if let watch { NotificationCenter.default.removeObserver(watch) } }
    }

    /// Stops making it, or playing it. What is half made is gone.
    func stop() {
        work?.cancel()
        work = nil
        progress = nil
        players.forEach { $0.pause() }
        players = []
        place = nil
        isLoading = false
    }

    func sent() { isSent = true }

    /// The preview is closed.
    func close() {
        stop()
        forget()
    }

    /// One that was not sent is of no more use.
    private func forget() {
        if let made, !isSent { Self.remove(made.url) }
        made = nil
    }

    private static func remove(_ url: URL) { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }
}
