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
    /// `words`: from when on, counted from the start of its page, and which word is said then, as the reciter's times count it. 0: none.
    struct Page { let verse: Int; let seconds: Double; let words: [(from: Double, word: Int)] }

    let pages: [Page]
    let seconds: Double

    /// Quiet before and after the recitation, so that no player cuts into it.
    static let lead = 0.3, tail = 0.7
    /// How long several ayat may take together, and how many they may be. One is never too long.
    static let mostSeconds = 60.0
    static let mostAyat = 10

    init(_ passage: RecitationPassage) {
        let whole = Self.lead + passage.seconds + Self.tail
        func at(_ ms: Double) -> Double { Self.lead + (ms - passage.from) / 1000 }
        let starts = passage.verses.enumerated().map { $0 == 0 ? 0 : at($1.from) } + [whole]
        pages = passage.verses.enumerated().map { index, verse in
            let start = starts[index], length = starts[index + 1] - start
            var words: [(from: Double, word: Int)] = []
            // In the order they are said: a reciter may go back to say some again.
            for word in verse.words.sorted(by: { $0.from < $1.from }) where words.last?.word != word.position {
                words.append((max(at(word.from) - start, 0), word.position))
            }
            if !words.isEmpty, index == passage.verses.count - 1 { words.append((whole - Self.tail - start, 0)) }
            return Page(verse: verse.verse, seconds: length, words: words.filter { $0.from < length })
        }
        seconds = whole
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

    /// `cards`: for each ayah of the passage, or one for a dua. The video is in a folder of its own. Cancelling stops it and leaves no file.
    static func file(_ cards: [Card], look: ShareLook, recitation: URL, passage: RecitationPassage, progress: @escaping @MainActor (Double) -> Void) async throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("share-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        // A phone that goes to sleep stops the video being made.
        UIApplication.shared.isIdleTimerDisabled = true
        defer { UIApplication.shared.isIdleTimerDisabled = false }
        do {
            // The recitation is one piece from the first ayah to the last, as it was recorded.
            let part = try await RecitationCut.part(recitation, from: passage.from, to: passage.to, in: folder) { progress($0 * sound) }
            let voice = folder.appendingPathComponent("voice.m4a"), silent = folder.appendingPathComponent("picture.mp4")
            try await write(part.file, from: passage.from / 1000 - part.start, seconds: passage.seconds, to: voice)
            progress(sound)

            let plan = ShareVideoPlan(passage)
            let writer = try QaidaVideoWriter(to: silent, size: look.shape.size, bits: 1_500_000)
            var done = 0.0
            for (page, card) in zip(plan.pages, cards) {
                // The words keep their size while they are marked.
                guard let fit = ShareCard.fit(card.content, look) else { throw CocoaError(.fileWriteUnknown) }
                let words = [(from: 0.0, word: 0)] + (look.marksWords ? page.words : [])
                for (index, word) in words.enumerated() {
                    let seconds = (index + 1 < words.count ? words[index + 1].from : page.seconds) - word.from
                    if seconds <= 0 { continue }
                    try Task.checkCancellation()
                    try await writer.add(slide(card.content, look, fit: fit, marked: word.word > 0 ? card.letters(word.word) : nil), seconds: seconds)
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

    private static func slide(_ content: ShareCardContent, _ look: ShareLook, fit: ShareFit, marked: Range<Int>?) throws -> CGImage {
        let renderer = ImageRenderer(content: ShareCard(content: content, look: look, fit: fit, marked: marked))
        renderer.scale = QaidaVideoExporter.scale
        renderer.isOpaque = true
        guard let image = renderer.cgImage else { throw CocoaError(.fileWriteUnknown) }
        return image
    }

    /// How many seconds a recording may be shorter than its times say: the end of a file.
    private nonisolated static let missing = 0.5

    /// The recitation as mono AAC at its own sample rate, with the quiet before and after it. It is read and written a piece at a time.
    private nonisolated static func write(_ source: URL, from: Double, seconds: Double, to url: URL) async throws {
        let file = try AVAudioFile(forReading: source)
        let rate = file.processingFormat.sampleRate, channels = Int(file.processingFormat.channelCount)
        let first = AVAudioFramePosition((max(from, 0) * rate).rounded()), wanted = Int((seconds * rate).rounded())
        let count = min(wanted, Int(file.length - first))
        // A recitation that is not all there is not sent: it would stop in the middle of an ayah.
        guard Double(wanted - count) <= missing * rate, count > 0 else { throw CocoaError(.fileReadCorruptFile) }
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

        func quiet(_ seconds: Double) throws {
            var left = Int(seconds * rate)
            while left > 0 {
                let part = min(left, size)
                for index in 0..<part { samples[index] = 0 }
                mono.frameLength = AVAudioFrameCount(part)
                try made.write(from: mono)
                left -= part
            }
        }

        try quiet(ShareVideoPlan.lead)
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
        try quiet(ShareVideoPlan.tail + Double(wanted - count) / rate)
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

/// The video of the preview: whose voice it has, how far it is made, and playing it.
@Observable @MainActor
final class ShareFilm {
    /// What a video was made of: while none of it changes it is not made again.
    struct Order: Equatable {
        let cards: [ShareCardContent]
        let look: ShareLook
        let reciter: Int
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
    /// How many ayat there is time for.
    private(set) var most = 1
    /// From 0 to 1, while it is made.
    private(set) var progress: Double?
    /// Plays it over its card.
    private(set) var player: AVPlayer?

    var count: Int { min(wanted, most) }

    /// Whose recitation it is.
    @ObservationIgnored private var heard = 0
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var ended: NSObjectProtocol?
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
        most = piece.verse.map { RecitationPassage.most(found.verses, verse: $0, limit: ShareVideoPlan.mostAyat, seconds: ShareVideoPlan.mostSeconds) } ?? 1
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
        progress = 0
        work = Task { [weak self] in
            do {
                let url = try await ShareVideoMaker.file(cards, look: order.look, recitation: recitation.url, passage: passage) { [weak self] done in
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

    func play(_ url: URL) {
        MushafAudio.shared.pause()
        ArabicPlayer.shared.stop()
        Praise.shared.stop()
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        try? AVAudioSession.sharedInstance().setActive(true)
        let next = AVPlayer(url: url)
        ended = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: next.currentItem, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.stop() }
        }
        player = next
        next.play()
    }

    /// Pauses, and goes on.
    func toggle() {
        guard let player else { return }
        if player.timeControlStatus == .paused { player.play() } else { player.pause() }
    }

    /// Stops making it, or playing it. What is half made is gone.
    func stop() {
        work?.cancel()
        work = nil
        progress = nil
        player?.pause()
        player = nil
        if let ended { NotificationCenter.default.removeObserver(ended) }
        ended = nil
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

/// The video alone, without buttons over the ayah.
struct ShareFilmView: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> Screen { Screen() }
    func updateUIView(_ screen: Screen, context: Context) { screen.layer.player = player }

    final class Screen: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        override var layer: AVPlayerLayer { super.layer as! AVPlayerLayer }
    }
}
