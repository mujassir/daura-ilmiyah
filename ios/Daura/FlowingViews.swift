import SwiftUI

// Ayah by Ayah: the Qur'an one ayah after the other in the chosen Arabic font and size, with a translation.
// It works like the 15- and 16-line mushafs: it opens where you left off, plays the same reciters
// with the word being recited highlighted, keeps the same ayah bookmarks, and has the same index and search.

struct FlowingVerse: Identifiable, Codable {
    let ayah: Int
    /// The ayah's words in order, without the ayah-end sign; word n is position n in the reciters' timings.
    let words: [String]
    /// The same words as the Madinah Mushaf's fonts draw them, followed by the ayah-end sign.
    let glyphs: [MadinahFont.Glyph]
    /// The same words as the King Fahd Complex spells them, for its ordinary font.
    let hafs: [String]
    let translation: String
    var id: Int { ayah }
    var arabic: String { words.joined(separator: " ") }
}

extension QuranAPI {
    static func flowingVerses(chapter: Int, translation: Int) async throws -> [FlowingVerse] {
        struct Wrap: Decodable { var verses: [Raw] }
        struct Raw: Decodable {
            var verse_number: Int
            var words: [Word]?
            var text_uthmani: String?
            var translations: [Tr]?
        }
        struct Word: Decodable {
            var position: Int
            var char_type_name: String
            var text_uthmani: String?
            var text_qpc_hafs: String?
            var code_v2: String?
            var v2_page: Int?
        }
        struct Tr: Decodable { var text: String }
        // A translation from elsewhere is fetched beside the Arabic.
        let elsewhere = QuranTranslation.find(translation)?.quranEncKey != nil
        async let others = elsewhere ? Self.translation(chapter: chapter, id: translation) : []
        let url = API.quranURL("verses/by_chapter/\(chapter)", query: [
            "language": "en",
            "words": "true",
            "word_fields": "text_uthmani,text_qpc_hafs,code_v2,v2_page",
            "fields": "text_uthmani",
            "translations": elsewhere ? "" : "\(translation)",
            "per_page": "300",
        ])
        let wrap = try await APIClient().get(url, as: Wrap.self)
        let texts = try await others
        return wrap.verses.map { raw in
            let all = (raw.words ?? []).sorted { $0.position < $1.position }
            let glyphs = all.compactMap { word in
                word.code_v2.flatMap { code in word.v2_page.map { MadinahFont.Glyph(code: code, page: $0) } }
            }
            let hafs = all.compactMap(\.text_qpc_hafs)
            let words = all
                .filter { $0.char_type_name == "word" }
                .compactMap(\.text_uthmani)
            let fallback = (raw.text_uthmani ?? "").split(separator: " ").map(String.init)
            let text = texts.indices.contains(raw.verse_number - 1) ? texts[raw.verse_number - 1] : raw.translations?.first?.text
            let plain = (text ?? "")
                .replacingOccurrences(of: "<sup[^>]*>.*?</sup>", with: "", options: .regularExpression)
                .replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
            return FlowingVerse(ayah: raw.verse_number, words: words.isEmpty ? fallback : words,
                                glyphs: glyphs.count == all.count ? glyphs : [], hafs: hafs.count == all.count && !all.isEmpty ? hafs : fallback, translation: plain)
        }
    }
}

extension QuranAPI {
    /// The written translation of every ayah of a surah.
    static func translation(chapter: Int, id: Int) async throws -> [String] {
        if let key = QuranTranslation.find(id)?.quranEncKey {
            struct Surah: Decodable {
                let result: [Ayah]
                struct Ayah: Decodable { let translation: String }
            }
            let url = URL(string: "https://quranenc.com/api/v1/translation/sura/\(key)/\(chapter)")!
            let (data, _) = try await URLSession.shared.data(from: url)
            return try JSONDecoder().decode(Surah.self, from: data).result.map {
                $0.translation.replacingOccurrences(of: "\\[\\d+\\]", with: "", options: .regularExpression) // footnote numbers
                    .trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        struct Response: Decodable {
            let translations: [Item]
            struct Item: Decodable { let text: String }
        }
        guard let url = URL(string: "https://api.quran.com/api/v4/quran/translations/\(id)?chapter_number=\(chapter)") else { throw URLError(.badURL) }
        let (data, _) = try await URLSession.shared.data(from: url)
        return try JSONDecoder().decode(Response.self, from: data).translations.map {
            $0.text.replacingOccurrences(of: "<sup[^>]*>.*?</sup>", with: "", options: .regularExpression)
                .replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
        }
    }
}

/// Where a surah comes from without the internet: the Arabic that comes with the app, and whole surahs (with their
/// translation and the Madinah fonts' codes), kept for good once fetched.
enum FlowingStore {
    @MainActor static var verses: [String: [FlowingVerse]] = [:]

    private static let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("FlowingText-1", isDirectory: true)

    static func saved(_ key: String) async -> [FlowingVerse]? {
        await Task.detached(priority: .userInitiated) {
            guard let data = try? Data(contentsOf: folder.appendingPathComponent(key + ".json")) else { return nil }
            return try? JSONDecoder().decode([FlowingVerse].self, from: data)
        }.value
    }

    static func save(_ verses: [FlowingVerse], _ key: String) {
        Task.detached(priority: .utility) {
            try? Download.makeFolder(folder)
            try? JSONEncoder().encode(verses).write(to: folder.appendingPathComponent(key + ".json"), options: .atomic)
        }
    }

    /// The whole surah, if it was fetched before.
    @MainActor static func kept(_ surah: Int, translation: Int) async -> [FlowingVerse]? {
        let key = "\(surah)-\(translation)"
        if let whole = verses[key] { return whole }
        let whole = await saved(key)
        if let whole { verses[key] = whole }
        return whole
    }

    /// The whole surah from the internet, which is then kept.
    @MainActor static func fetch(_ surah: Int, translation: Int) async throws -> [FlowingVerse] {
        let key = "\(surah)-\(translation)"
        let whole = try await QuranAPI.flowingVerses(chapter: surah, translation: translation)
        try Task.checkCancellation()
        verses[key] = whole
        save(whole, key)
        return whole
    }

    /// The surah as well as it can be had within a few seconds: without internet, the Arabic alone.
    @MainActor static func forReading(_ surah: Int, translation: Int) async -> [FlowingVerse] {
        if let whole = await kept(surah, translation: translation) { return whole }
        let fetched = await withTaskGroup(of: [FlowingVerse]?.self) { group in
            group.addTask { try? await fetch(surah, translation: translation) }
            group.addTask { try? await Task.sleep(for: .seconds(6)); return nil }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
        if let fetched, !fetched.isEmpty { return fetched }
        return await builtIn(surah)
    }

    /// The surah's Arabic from the app itself, with no translation yet.
    static func builtIn(_ surah: Int) async -> [FlowingVerse] {
        guard let ayat = try? await RecitationChecker.surah(surah).ayat else { return [] }
        return ayat.enumerated().map { index, words in
            // The Madinah font has its own codes for sukoon and for a silent letter's mark, and numbers in a ring.
            let number = (index + 1).formatted(.number.grouping(.never).locale(Locale(identifier: "ar@numbers=arab")))
            let hafs = words.map { $0.replacingOccurrences(of: "\u{0652}", with: "\u{06E1}").replacingOccurrences(of: "\u{06DF}", with: "\u{0652}") }
            return FlowingVerse(ayah: index + 1, words: words, glyphs: [], hafs: hafs + [number], translation: "")
        }
    }
}

struct FlowingReaderView: View {
    @AppStorage("flowing.surah") private var savedSurah = 1
    @AppStorage("flowing.ayah") private var savedAyah = 1
    @AppStorage("quran.translation") private var translation = 20
    @AppStorage(FlowingLook.translationKey) private var showTranslation = false
    @AppStorage("quran.arabicSize") private var arabicSize = 28.0
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue
    @AppStorage("mushaf.ayahBookmarks") private var ayahBookmarksRaw = ""
    @AppStorage(TajweedColour.onKey) private var tajweed = false
    @AppStorage(TajweedProfile.key) private var tajweedProfile = TajweedProfile.tarteel.rawValue
    @AppStorage(FlowingLook.numbersKey) private var numbers = false
    @AppStorage(FlowingLook.lineHeightKey) private var lineHeight = FlowingLook.standard
    @AppStorage(FlowingLook.continuousKey) private var continuous = true
    @IndoPakParahs private var indoPak

    @State private var surah: Int
    /// The parah the page begins with: the surah's ayat before it are left out, and the page runs on through
    /// the surahs and the parahs after it.
    @State private var parah: Parah?
    /// What the page has: one surah, or the stretches of a page that runs on, as far as they are there.
    @State private var stretches: [FlowingStretch] = []
    @State private var isExtending = false
    @State private var loadError: String?
    /// The Arabic is showing while its translation is still on the way.
    @State private var fetching = false
    /// The row at the top: see `FlowingRow`.
    @State private var top: Int?
    /// The ayah the page has followed the reciter to, while no row is held at the top.
    @State private var followed: Int?
    /// How the lines are set; until then nothing of the text shows.
    @State private var isSet: FlowingSetting?
    @State private var width: CGFloat = 0
    /// Counts the times the text came.
    @State private var version = 0
    @State private var pendingAyah: Int?
    @State private var highlight: FlowingAyah?
    /// The band behind the ayah being recited, which is there only as the ayah begins.
    @State private var showsBand = true
    @State private var practice: QuranPractice?
    @Environment(\.dismiss) private var dismiss
    @State private var showLook = false
    @State private var isReading = false
    /// Reading Mode opens with the reader.
    @State private var opensReading: Bool
    /// The ayah it begins at, marked, when it opens so.
    @State private var begin: Int?
    /// Where Reading Mode stopped.
    @State private var readTo: FlowingReadingView.Place?
    @State private var scroll = ScrollBox()
    /// Two fingers are changing the size of the text, and do not scroll it.
    @State private var isPinching = false
    /// The page goes with the recitation: it was started here, or the reader was opened to listen.
    @State private var follows: Bool
    /// The page is where the user reads, and not where the reciter has brought it.
    @State private var reads: Bool
    @State private var tajweedAyah: TajweedAyahSheet.Ayah?
    @State private var sharing: SharePiece?

    private var chosen: QuranTranslation? { .find(translation) }
    private var model: MushafModel { .shared }
    private var audio: MushafAudio { .shared }

    /// Opens at the start of a surah when one is given, or at one of its ayat, marked; otherwise where reading stopped.
    /// `listening`: where the recitation is or was, which leaves the reading place as it is.
    /// `reading`: at once in Reading Mode.
    init(startSurah: Int? = nil, startAyah: Int? = nil, listening: Bool = false, reading: Bool = false) {
        let saved = max(1, UserDefaults.standard.integer(forKey: "flowing.surah"))
        let savedAyah = max(1, UserDefaults.standard.integer(forKey: "flowing.ayah"))
        _surah = State(initialValue: startSurah ?? saved)
        _pendingAyah = State(initialValue: startSurah == nil ? savedAyah : startAyah)
        _highlight = State(initialValue: listening ? nil : startSurah.flatMap { surah in startAyah.map { FlowingAyah(surah: surah, ayah: $0) } })
        _follows = State(initialValue: listening)
        _reads = State(initialValue: !listening)
        _opensReading = State(initialValue: reading)
    }

    /// Opens a parah as a page of its own.
    init(parah: Parah) {
        self.init(startSurah: parah.surah.id)
        _parah = State(initialValue: parah)
    }

    /// The first ayah on the page.
    private var firstAyah: Int { parah?.ayah ?? 1 }

    private var face: ArabicFont { .resolve(arabicFont) }
    /// Tajweed colours are switched on, and the font can show them.
    private var colouring: Bool { tajweed && TajweedLetters.covers(face) }

    private var setting: FlowingSetting {
        // Only what the text on the screen depends on.
        continuous ? FlowingSetting(isContinuous: true, surah: surah, version: version, face: face, size: arabicSize, width: width, colouring: colouring && TajweedLetters.shared.isLoaded)
            : FlowingSetting(isContinuous: false, face: .system, size: 0, width: 0, colouring: false)
    }

    private var verses: [FlowingVerse] { stretches.first?.verses ?? [] }

    /// The stretch of the page from an ayah, by its place in the Qur'an: to the end of its surah, or to the next parah
    /// on a page that runs on.
    private func stretch(from first: Int, text: MushafText) -> FlowingStretch {
        let surah = text.verseSurah[first]
        let end = first + (text.chapter(surah)?.ayahs ?? 1) - text.verseAyah[first]
        guard parah != nil else { return FlowingStretch(first: first, surah: surah, ayat: 1...(end - first + 1)) }
        let parahs = Parah.all(matching: "", indoPak: indoPak).map { ($0, text.verseIndex(surah: $0.surah.id, ayah: $0.ayah) ?? 0) }
        let last = min(end, (parahs.first { $0.1 > first }?.1 ?? .max) - 1)
        return FlowingStretch(first: first, surah: surah, ayat: text.verseAyah[first]...text.verseAyah[last], parah: parahs.first { $0.1 == first }?.0)
    }

    /// The one that the page begins with, also before its text is there.
    private func firstStretch(_ text: MushafText) -> FlowingStretch {
        stretches.first ?? stretch(from: text.verseIndex(surah: surah, ayah: firstAyah) ?? 0, text: text)
    }

    /// The rows of the page. A title shows before its text is there.
    private func rows(_ text: MushafText) -> [FlowingRow] {
        (stretches.isEmpty ? [firstStretch(text)] : stretches).flatMap { stretch -> [FlowingRow] in
            let title = FlowingRow(id: stretch.titleID, stretch: stretch)
            if isSet?.isContinuous == true { return [title] + stretch.lines.map { FlowingRow(id: $0.rowID, stretch: stretch, line: $0) } }
            if continuous { return [title] }
            return [title] + stretch.verses.map { FlowingRow(id: stretch.verse($0.ayah) + 1, stretch: stretch, verse: $0) }
        }
    }

    /// The ayah at a row, by its place in the Qur'an. A title stands for the first ayah below it.
    private func verse(at row: Int?) -> Int? {
        guard let row else { return nil }
        if row < 0 { return -row - 1 }
        if row < FlowingRow.lineIDs { return row - 1 }
        for stretch in stretches {
            if let line = stretch.lines.first(where: { $0.rowID == row }) { return stretch.verse(line.place) }
        }
        return nil
    }

    private var isAtTitle: Bool { top.map { $0 < 0 } ?? (followed == nil) }

    /// The ayah that the page is at.
    private var current: Int? { verse(at: top) ?? followed }

    /// The surah and the ayah at the top.
    private var here: FlowingAyah {
        guard let verse = current, let text = model.text else { return FlowingAyah(surah: surah, ayah: firstAyah) }
        return FlowingAyah(surah: text.verseSurah[verse], ayah: text.verseAyah[verse])
    }

    /// The row where an ayah starts. The first one of a stretch is shown with the title.
    private func rowID(_ verse: Int) -> Int? {
        guard let stretch = stretches.first(where: { $0.has(verse) }) else { return nil }
        guard verse > stretch.first else { return stretch.titleID }
        guard isSet?.isContinuous == true else { return verse + 1 }
        let ayah = stretch.ayat.lowerBound + verse - stretch.first
        return stretch.lines.first { $0.parts.contains { $0.ayah == ayah && $0.words[0].position == 1 } }?.rowID ?? stretch.titleID
    }

    private var ayahBookmarks: Set<Int> { Set(ayahBookmarksRaw.split(separator: ",").compactMap { Int($0) }) }

    private var recitedVerse: Int? {
        audio.state == .idle ? nil : audio.word.flatMap { model.text?.verseIndex(forWord: $0) }
    }

    /// The word being recited: its ayah and its position in that ayah.
    private var active: (surah: Int, ayah: Int, position: Int)? {
        guard audio.state != .idle, let word = audio.word, let text = model.text else { return nil }
        let verse = text.verseIndex(forWord: word)
        return (text.verseSurah[verse], text.verseAyah[verse], word - text.verseFirst[verse] + 1)
    }

    var body: some View {
        Group {
            if let text = model.text {
                reader(text: text)
            } else {
                LoadingState(text: "Opening the Qur'an…")
            }
        }
        .dauraScreen(readable: false) // the whole width
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .toolbar { toolbar }
        // Nothing to see until Reading Mode is over it.
        .overlay { if opensReading { Palette.canvas.ignoresSafeArea() } }
        .sheet(isPresented: $showLook) { FlowingLookView() }
        .sharePreview($sharing)
        .task(id: setting) { await setText(setting) }
        .sheet(item: $tajweedAyah) { TajweedAyahSheet(ayah: $0, face: face, look: TajweedLook(profile: tajweedProfile)) }
        .navigationDestination(item: $practice) { $0.screen }
        .fullScreenCover(isPresented: $isReading) {
            if let text = model.text {
                FlowingReadingView(text: text, surah: begin.map { text.verseSurah[$0] } ?? here.surah, ayah: begin.map { text.verseAyah[$0] } ?? here.ayah, begin: begin.map { ReadingAyah.begin(in: $0, text: text) },
                                   translation: translation, showTranslation: showTranslation) { readTo = $0 }
            }
        }
        .onChange(of: isReading) { _, reading in
            // Back to the Qur'an tab, which is there as Reading Mode goes down. The place is kept for next time.
            guard !reading else { return }
            ReadingAyah.isOpen = false
            if let readTo { (savedSurah, savedAyah) = (readTo.surah, max(1, readTo.ayah)) }
            reads = false // this page, still at the old place, must not save it again
            var still = Transaction()
            still.disablesAnimations = true
            withTransaction(still) {
                dismiss()
                QuranTab.shared.show()
            }
        }
        .task {
            UserDefaults.standard.set(QuranResume.flowing, forKey: QuranResume.readerKey)
            await model.load(.fifteen)
            guard opensReading, let text = model.text, let verse = QuranResume.verse(in: text) else { opensReading = false; return }
            if colouring { await TajweedLetters.shared.load() } // the text would change under Reading Mode
            await openReading { startReading(at: verse) }
        }
        .task(id: "\(surah)-\(translation)-\(parah?.id ?? 0)") { await load() }
        .task(id: colouring) { if colouring { await TajweedLetters.shared.load() } }
        .task(id: recitedVerse) {
            showsBand = true
            guard recitedVerse != nil, (try? await Task.sleep(for: .seconds(1))) != nil else { return }
            withAnimation(.easeOut(duration: 0.6)) { showsBand = false }
        }
        .onChange(of: audio.word) { _, word in follow(word) }
        .onChange(of: audio.state) { old, new in
            if old == .idle || old == .paused, new == .loading || new == .playing {
                highlight = nil // where it began; the band goes with the reciter now
                listen()
            }
        }
        .onChange(of: top) {
            // On a page that runs on, a title is its first ayah's place.
            if reads, verse(at: top) != nil, !isAtTitle || parah != nil { (savedSurah, savedAyah) = (here.surah, here.ayah) }
            Task { await extend() }
        }
        .onChange(of: followed) { Task { await extend() } }
        .onAppear {
            if reads, let parah, top == nil { (savedSurah, savedAyah) = (parah.surah.id, parah.ayah) }
        }
        .alert("Recitation", isPresented: Binding(get: { audio.error != nil }, set: { if !$0 { audio.error = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(audio.error ?? "")
        }
    }

    // MARK: Layout

    private func reader(text: MushafText) -> some View {
        ScrollViewReader { proxy in
            page(text: text).onAppear { scroll.proxy = proxy }
        }
    }

    private func page(text: MushafText) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                let height = FlowingLook.lineHeight(lineHeight, face: face, size: arabicSize)
                // Their own ids, not ones given with `.id`: a page is only found by those before its lines are drawn.
                ForEach(rows(text)) { row in
                    if let line = row.line {
                        lineRow(line, surah: row.stretch.surah, height: height, text: text)
                    } else if let verse = row.verse {
                        self.row(verse, surah: row.stretch.surah, text: text)
                    } else {
                        title(row.stretch, text: text)
                    }
                }
                if parah == nil {
                    if !verses.isEmpty { surahNavigation(text: text).padding(.vertical, 24) }
                } else if !stretches.isEmpty, stretches.last?.end != text.verseSurah.count - 1 {
                    ProgressView().frame(maxWidth: .infinity).padding(40)
                }
            }
            .scrollTargetLayout()
            .environment(\.isReadingAloud, true) // the glossy highlight of Reading Mode, on the reciter's word
            .environment(\.wordMark, scroll.word)
            .background { ScrollFinder { scroll.view = $0 } }
        }
        // The whole width, as the reader asked for; margins, not padding: keeping the place would shift the page sideways.
        .contentMargins(.horizontal, Device.isPad ? 32 : 16, for: .scrollContent)
        .scrollPosition(id: $top, anchor: .top)
        .scrollDisabled(isPinching)
        .gesture(PinchGesture(onBegin: beginPinch, onChange: { factor, _ in pinch(factor) }, onEnd: endPinch))
        .onScrollPhaseChange { _, phase in
            if phase == .interacting { ReadingAyah.kept = nil }
            if phase != .idle, !follows || audio.state == .idle || audio.state == .paused { reads = true }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 - (Device.isPad ? 64 : 32) }
        .safeAreaInset(edge: .bottom) {
            MushafControls(text: text, startVerse: startVerse(text: text),
                           translation: showTranslation ? translation : 0)
                .besideReadingButton(startReading)
                .readingButton(startReading)
                .readableBar()
                .padding(.bottom, 4)
        }
    }

    /// The title of a surah, a parah, or both where they start together. The first one also tells how the loading goes.
    private func title(_ stretch: FlowingStretch, text: MushafText) -> some View {
        VStack(spacing: 0) {
            if stretch.ayat.lowerBound == 1 {
                FlowingHeader(surah: stretch.surah, text: text, parah: stretch.parah)
            } else if let parah = stretch.parah {
                ParahHeader(parah: parah)
            }
            if stretch.first == firstStretch(text).first {
                if verses.isEmpty && loadError == nil {
                    ProgressView().frame(maxWidth: .infinity).padding(40)
                }
                if loadError != nil, !verses.isEmpty, showTranslation {
                    HStack {
                        Label("The translation needs internet the first time.", systemImage: "wifi.slash")
                            .font(.footnote).foregroundStyle(Palette.muted)
                        Spacer()
                        Button("Try Again") { Task { await load() } }.font(.footnote.weight(.semibold))
                    }
                    .padding(.top, 20)
                }
                if let loadError, verses.isEmpty {
                    ContentUnavailableView {
                        Label("Could not load this surah", systemImage: "wifi.slash")
                    } description: {
                        Text(loadError)
                    } actions: {
                        Button("Try Again") { Task { await load() } }
                    }
                }
            }
        }
        .padding(.top, stretch.first == firstStretch(text).first ? 0 : 20)
        .padding(.bottom, 12)
    }

    private func row(_ verse: FlowingVerse, surah: Int, text: MushafText) -> some View {
        let global = text.verseIndex(surah: surah, ayah: verse.ayah) ?? 0
        let marked = ayahBookmarks.contains(global)
        let playing = active.map { $0.surah == surah && $0.ayah == verse.ayah } ?? false
        return VStack(alignment: .leading, spacing: 12) {
            // The number and the bookmark stand in the corner, beside the Arabic.
            HStack(alignment: .top, spacing: 8) {
                if numbers || marked {
                    VStack(spacing: 6) {
                        if numbers { AyahNumber(number: verse.ayah) }
                        if marked {
                            Image(systemName: "bookmark.fill")
                                .font(.footnote)
                                .foregroundStyle(Palette.gold)
                                .accessibilityLabel("Bookmarked")
                        }
                    }
                }
                FlowingArabic(verse: verse, surah: surah, current: playing ? active?.position : nil)
            }
            if showTranslation && verse.translation.isEmpty && fetching {
                // About as long as the translation will be, so the page moves little when it comes.
                Text(String(repeating: "translation ", count: max(2, verse.words.count)))
                    .font(.body)
                    .foregroundStyle(.tertiary)
                    .redacted(reason: .placeholder)
                    .accessibilityHidden(true)
            }
            if showTranslation && !verse.translation.isEmpty {
                Text(verse.translation)
                    .foregroundStyle(playing && audio.translating ? Palette.green : chosen?.rightToLeft == true ? Palette.ink : .secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .multilineTextAlignment(.leading)
                    .translationText(chosen, font: .body)
            }
        }
        .padding(.vertical, 16)
        .padding(.horizontal, 8)
        .background {
            if highlight == FlowingAyah(surah: surah, ayah: verse.ayah) || playing {
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(Palette.gold.opacity(!playing ? 0.14 : showsBand ? 0.09 : 0))
            }
        }
        .padding(.horizontal, -8)
        .background {
            if verse.ayah.isMultiple(of: 2) {
                Palette.stripe.padding(.horizontal, -16) // out to the edges of the screen, past the content margins
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { choose(FlowingAyah(surah: surah, ayah: verse.ayah), text: text) }
        .contextMenu { actions(verse, surah: surah, text: text) }
    }

    private func lineRow(_ line: FlowingLine, surah: Int, height: CGFloat, text: MushafText) -> some View {
        FlowingLineView(line: line, setting: setting, height: height, current: active.flatMap { $0.surah == surah ? ($0.ayah, $0.position) : nil },
                        chosen: highlight.flatMap { $0.surah == surah ? $0.ayah : nil }, showsBand: showsBand,
                        isBookmarked: { ayahBookmarks.contains(text.verseIndex(surah: surah, ayah: $0) ?? -1) },
                        onTap: { choose(FlowingAyah(surah: surah, ayah: $0), text: text) }) { ayah in
            if let verse = stretches.first(where: { $0.surah == surah && $0.ayat.contains(ayah) })?.verses.first(where: { $0.ayah == ayah }) {
                actions(verse, surah: surah, text: text)
            }
        }
    }

    private func choose(_ ayah: FlowingAyah, text: MushafText) {
        if audio.state == .playing || audio.state == .paused {
            listen()
            Task { await audio.play(fromVerse: text.verseIndex(surah: ayah.surah, ayah: ayah.ayah) ?? 0, text: text) }
        } else {
            withAnimation(.snappy) { highlight = highlight == ayah ? nil : ayah }
        }
    }

    @ViewBuilder private func actions(_ verse: FlowingVerse, surah: Int, text: MushafText) -> some View {
        let global = text.verseIndex(surah: surah, ayah: verse.ayah) ?? 0
        let marked = ayahBookmarks.contains(global)
        Group {
            Button {
                toggleBookmark(global)
            } label: {
                Label(marked ? "Remove Ayah Bookmark" : "Bookmark Ayah \(surah):\(verse.ayah)",
                      systemImage: marked ? "bookmark.slash" : "bookmark")
            }
            Divider()
            Button {
                highlight = nil
                listen()
                Task { await audio.play(fromVerse: global, text: text) }
            } label: {
                Label("Play from This Ayah", systemImage: "play.fill")
            }
            if colouring {
                Button {
                    tajweedAyah = .init(title: "Tajweed in \(surah):\(verse.ayah)", words: text.wordRange(global))
                } label: {
                    Label("Tajweed in This Ayah", systemImage: "paintpalette")
                }
            }
            Button {
                UIPasteboard.general.string = share(verse, surah: surah, text: text)
            } label: {
                Label("Copy Ayah", systemImage: "doc.on.doc")
            }
            Button { sharing = .ayah(global, text: text) } label: {
                Label("Share", systemImage: "square.and.arrow.up")
            }
        }
    }

    private func surahNavigation(text: MushafText) -> some View {
        HStack {
            if surah > 1, let previous = text.chapter(surah - 1) {
                Button { read(); open(surah - 1, ayah: nil) } label: {
                    Label(previous.name, systemImage: "chevron.left")
                }
            }
            Spacer()
            if surah < 114, let next = text.chapter(surah + 1) {
                Button { read(); open(surah + 1, ayah: nil) } label: {
                    Label(next.name, systemImage: "chevron.right").labelStyle(TrailingIconLabelStyle())
                }
            }
        }
        .buttonStyle(.bordered)
        .tint(Palette.green)
    }

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .principal) {
            let title = isAtTitle ? stretches.first { $0.titleID == top } : nil
            FlowingTitle(surah: here.surah, chapter: model.text?.chapter(here.surah), ayah: isAtTitle ? nil : here.ayah,
                         parah: title.map { $0.parah?.id } ?? (isAtTitle ? parah?.id : nil))
        }
        ToolbarItem(placement: .topBarTrailing) {
            QuranMoreMenu(title: "View Options", symbol: "textformat.size", surah: here.surah,
                          hasTajweed: true,
                          action: { showLook = true }, open: { practice = $0 })
        }
    }

    // MARK: Actions

    private func beginPinch() {
        scroll.pinched = current
        scroll.size = arabicSize
        isPinching = true
    }

    /// The same sizes as the slider in View Options.
    private func pinch(_ factor: CGFloat) {
        guard let size = scroll.size else { return }
        let new = min(max(size * factor, 20), 52)
        scroll.size = new
        if new.rounded() != arabicSize.rounded() { arabicSize = new.rounded() }
    }

    private func endPinch() {
        scroll.pinched = nil
        scroll.size = nil
        isPinching = false
    }

    /// Reading Mode has no player, so what plays stops.
    private func startReading() { startReading(at: nil) }

    /// `verse`: the ayah to begin at, marked, and not the one on the screen.
    private func startReading(at verse: Int?) {
        opensReading = false
        begin = verse
        audio.pause()
        read()
        showLook = false
        readTo = nil
        ReadingAyah.isOpen = true
        isReading = true
    }

    /// The page goes with the reciter from here.
    private func listen() {
        follows = true
        reads = false
        scroll.line = nil
        scroll.row = nil
    }

    /// The user goes on by themselves.
    private func read() {
        follows = false
        reads = true
    }

    private func load() async {
        loadError = nil
        fetching = false
        let whole = await FlowingStore.kept(surah, translation: translation)
        guard !Task.isCancelled else { return }
        if let whole {
            await show(whole)
            await goToPending()
            await goOn()
            return
        }
        // The Arabic at once; the rest when it arrives.
        let arabic = await FlowingStore.builtIn(surah)
        guard !Task.isCancelled else { return }
        await show(arabic)
        fetching = true
        await goToPending()
        do {
            let loaded = try await FlowingStore.fetch(surah, translation: translation)
            guard !Task.isCancelled else { return }
            await show(loaded)
        } catch {
            guard !Task.isCancelled else { return }
            loadError = error.localizedDescription
        }
        fetching = false
        await goOn()
    }

    private func show(_ loaded: [FlowingVerse]) async {
        // The text of the page tells where the surahs and the parahs start.
        while model.text == nil { do { try await Task.sleep(for: .milliseconds(20)) } catch { return } }
        guard let text = model.text else { return }
        var first = firstStretch(text)
        first.verses = loaded.filter { first.ayat.contains($0.ayah) }
        first.translation = translation
        if stretches.isEmpty { stretches = [first] } else { stretches[0] = first }
        version += 1
    }

    /// Brings another translation to the stretches after the first, and keeps enough ayat below the one at the top.
    private func goOn() async {
        guard parah != nil else { return }
        var changed = false
        for old in stretches.dropFirst() where old.translation != translation {
            let loaded = await FlowingStore.forReading(old.surah, translation: translation)
            guard !Task.isCancelled else { return }
            guard !loaded.isEmpty, let index = stretches.firstIndex(where: { $0.first == old.first }) else { continue }
            stretches[index].verses = loaded.filter { old.ayat.contains($0.ayah) }
            stretches[index].translation = translation
            changed = true
        }
        if changed { version += 1 }
        // On its own: the task of the loading stops with every change.
        Task { await extend() }
    }

    /// Adds the stretches after the last one, until enough ayat are below the one at the top to fill the screen.
    /// Each is added whole, with its translation: text that came later would move the page.
    private func extend() async {
        guard let page = parah?.id, !isExtending, let text = model.text else { return }
        isExtending = true
        defer { isExtending = false }
        while parah?.id == page, let last = stretches.last, last.end + 1 < text.verseSurah.count {
            let at = current ?? stretches[0].first
            guard stretches.lazy.filter({ $0.first > at }).map(\.ayat.count).reduce(0, +) < 25 else { return }
            var next = stretch(from: last.end + 1, text: text)
            let chosen = translation
            let loaded = await FlowingStore.forReading(next.surah, translation: chosen)
            guard !loaded.isEmpty else { return }
            next.verses = loaded.filter { next.ayat.contains($0.ayah) }
            next.translation = chosen
            let set = isSet
            if let set, set.isContinuous { next.lines = await set.lines(next.verses, surah: next.surah, text: text) }
            // Something was chosen or opened meanwhile, or the running text is not set yet.
            guard set == isSet, continuous == (set?.isContinuous ?? false), chosen == translation, stretches.last?.first == last.first else {
                do { try await Task.sleep(for: .milliseconds(50)) } catch { return }
                continue
            }
            stretches.append(next)
        }
    }

    private func goToPending() async {
        // The running text goes there itself, once its lines are set.
        if !continuous, let verse = pendingVerse {
            pendingAyah = nil
            try? await Task.sleep(for: .milliseconds(80))
            await place(at: verse)
        }
    }

    /// The ayah to go to, by its place in the Qur'an.
    private var pendingVerse: Int? { pendingAyah.flatMap { model.text?.verseIndex(surah: surah, ayah: $0) } }

    /// Sets the text as it was chosen, and stays at the ayah it was at.
    private func setText(_ new: FlowingSetting) async {
        guard new != isSet else { return }
        guard new.isContinuous else {
            let place = current
            let was = isSet
            isSet = new
            for index in stretches.indices { stretches[index].lines = [] }
            guard was != nil, let place, !verses.isEmpty else { return }
            await stay(at: place)
            return
        }
        guard !verses.isEmpty, width > 0, let text = model.text else { return }
        // The sliders pass many sizes on their way.
        if isSet?.isContinuous == true, isSet?.version == new.version { try? await Task.sleep(for: .milliseconds(60)) }
        guard !Task.isCancelled else { return }
        // Also those that are added meanwhile.
        var set: [Int: [FlowingLine]] = [:]
        while let next = stretches.first(where: { set[$0.first] == nil }) {
            set[next.first] = await new.lines(next.verses, surah: next.surah, text: text)
            guard !Task.isCancelled else { return }
        }
        let place = pendingVerse ?? scroll.pinched ?? current
        pendingAyah = nil
        for index in stretches.indices { stretches[index].lines = set[stretches[index].first] ?? [] }
        isSet = new
        if let place { await stay(at: place) }
        Task { await extend() }
    }

    private func stay(at verse: Int) async {
        top = nil
        try? await Task.sleep(for: .milliseconds(50))
        guard !Task.isCancelled else {
            if stretches.first?.has(verse) == true { pendingAyah = model.text?.verseAyah[verse] } else { top = rowID(verse) }
            return
        }
        await place(at: verse)
    }

    private func place(at verse: Int) async {
        if let row = rowID(verse) { await go(to: row) }
    }

    /// To a row. `top` alone tells which row it is, but may leave a page of new rows at its start. Twice: the first time, the heights
    /// of the rows above are guesses.
    private func go(to row: Int) async {
        top = row
        for _ in 1...2 {
            try? await Task.sleep(for: .milliseconds(60))
            guard !Task.isCancelled, let view = scroll.view, !view.isTracking || isPinching else { return }
            scroll.proxy?.scrollTo(row, anchor: .top)
        }
    }

    /// A surah of its own, unless the page has the ayah already.
    private func open(_ target: Int, ayah: Int?) {
        highlight = nil
        if let row = model.text?.verseIndex(surah: target, ayah: ayah ?? 1).flatMap(rowID) {
            withAnimation(.snappy) { top = row }
            return
        }
        pendingAyah = ayah ?? 1
        guard target != surah || parah != nil else { return } // it is on its way
        top = nil
        followed = nil
        stretches = []
        parah = nil
        surah = target
    }

    /// Keeps the ayah being recited in view, and turns to the next surah when the recitation does.
    private func follow(_ word: Int?) {
        guard follows, let word, let text = model.text else { return }
        let verse = text.verseIndex(forWord: word)
        guard let stretch = stretches.first(where: { $0.has(verse) }) else {
            open(text.verseSurah[verse], ayah: text.verseAyah[verse])
            return
        }
        if isSet?.isContinuous == true {
            // The line before it at the top, or the title. Only as the line changes, so that the user can look elsewhere meanwhile.
            guard let index = stretch.lines.lastIndex(where: { $0.id <= word }) else { return }
            let row = index == 0 ? stretch.titleID : stretch.lines[index - 1].rowID
            guard scroll.row != row else { return }
            scroll.row = row
            if scroll.view?.isTracking != true { withAnimation(.snappy) { top = row } }
            return
        }
        let row = rowID(verse)
        let title = verse == stretch.first ? stretch.titleID : nil
        scroll.following?.cancel()
        scroll.following = Task {
            try? await Task.sleep(for: .milliseconds(50)) // until the word is marked
            guard !Task.isCancelled, !keepInView(verse, startsAyah: word == text.verseFirst[verse], title: title) else { return }
            // Too far away to have been drawn.
            withAnimation(.snappy) { top = row }
            try? await Task.sleep(for: .milliseconds(450))
            if !Task.isCancelled { _ = keepInView(verse, startsAyah: word == text.verseFirst[verse], title: title) }
        }
    }

    /// For ayat on lines of their own: keeps the line being recited in the second row. Line by line, as an ayah may be
    /// longer than the screen. Under a `title`, the first line has the whole title above it. False when the word is not on the page.
    private func keepInView(_ verse: Int, startsAyah: Bool, title: Int?) -> Bool {
        guard let view = scroll.view, let word = scroll.word.view, word.window != nil, word.isDescendant(of: view) else { return false }
        let height = FlowingLook.lineHeight(lineHeight, face: face, size: arabicSize)
        let line = word.convert(word.bounds, to: view).midY - height / 2
        if startsAyah { scroll.ayah = line }
        // Only as the line changes, so that the user can look elsewhere on the page meanwhile.
        if let last = scroll.line, abs(last - line) < height / 2 { return true }
        scroll.line = line
        guard !view.isTracking else { return true }
        // Between two ayat on lines of their own there is some room.
        let isFirst = scroll.ayah.map { abs($0 - line) < height / 2 } ?? false
        if let title, isFirst {
            if top != title { withAnimation(.snappy) { top = title } }
            return true
        }
        let above = height + (isFirst ? 32 : 0)
        let inset = view.adjustedContentInset
        let end = max(-inset.top, view.contentSize.height + inset.bottom - view.bounds.height)
        let offset = min(max(line - above - inset.top, -inset.top), end)
        if abs(offset - view.contentOffset.y) > 2 {
            top = nil // or the page would go back to that row with the next word
            followed = verse
            view.setContentOffset(CGPoint(x: view.contentOffset.x, y: offset), animated: !UIAccessibility.isReduceMotionEnabled)
        }
        return true
    }

    private func startVerse(text: MushafText) -> Int {
        let start = highlight ?? here
        return text.verseIndex(surah: start.surah, ayah: start.ayah) ?? text.verseIndex(surah: surah, ayah: 1) ?? 0
    }

    private func toggleBookmark(_ verse: Int) {
        var set = ayahBookmarks
        if set.contains(verse) { set.remove(verse) } else { set.insert(verse) }
        ayahBookmarksRaw = set.sorted().map(String.init).joined(separator: ",")
    }

    private func share(_ verse: FlowingVerse, surah: Int, text: MushafText) -> String {
        let name = text.chapter(surah)?.name ?? ""
        return "\(verse.arabic)\n\n\(verse.translation)\n— \(name) \(surah):\(verse.ayah)"
    }
}

private struct FlowingAyah: Equatable {
    let surah: Int, ayah: Int
}

/// Ayat of one surah under one title: all of them, or on a page that runs on, as far as the next parah.
private struct FlowingStretch {
    /// Its first ayah's place in the Qur'an.
    let first: Int
    let surah: Int
    let ayat: ClosedRange<Int>
    /// The parah that starts here.
    var parah: Parah?
    var verses: [FlowingVerse] = []
    var lines: [FlowingLine] = []
    /// The one that `verses` have.
    var translation = 0

    var end: Int { first + ayat.count - 1 }
    var titleID: Int { -(first + 1) }
    func has(_ verse: Int) -> Bool { (first...end).contains(verse) }
    func verse(_ ayah: Int) -> Int { first + ayah - ayat.lowerBound }
}

/// A title, an ayah, or a line of the running text.
private struct FlowingRow: Identifiable {
    /// An ayah's place in the Qur'an, from 1; the same below zero for the title above it; and for a line, the place of
    /// its first word above all those.
    let id: Int
    let stretch: FlowingStretch
    var verse: FlowingVerse?
    var line: FlowingLine?

    static let lineIDs = 10_000
}

private extension FlowingLine {
    var rowID: Int { id + FlowingRow.lineIDs }
}

/// Holds the reader's scroll view.
@MainActor private final class ScrollBox {
    weak var view: UIScrollView?
    var proxy: ScrollViewProxy?
    let word = WordMark()
    /// The row put at the top for the line being recited, on a page that runs on.
    var row: Int?
    /// Of ayat on lines of their own: the top of the line being recited, and of the first line of its ayah, down the page.
    var line: CGFloat?
    var ayah: CGFloat?
    var following: Task<Void, Never>?
    /// While two fingers change the size of the text: the ayah that stays at the top, and the size, which is stored in whole points.
    var pinched: Int?
    var size: CGFloat?
}

/// The card a parah opens with: its number, and from where to where it goes.
struct ParahHeader: View {
    let parah: Parah

    var body: some View {
        ParahTitle(parah: parah).titleRules().padding(.top, 8)
    }
}

/// A parah's number, from where to where it goes, and its name.
private struct ParahTitle: View {
    let parah: Parah

    var body: some View {
        HStack(spacing: 14) {
            Medallion(number: parah.id)
            Text(parah.span)
                .font(.footnote.weight(.medium))
                .foregroundStyle(Palette.ink)
                .lineLimit(2)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(parah.name)
                .arabicFont(size: 26, relativeTo: .title2)
                .foregroundStyle(Palette.green)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .layoutPriority(1)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(parah.title), \(parah.name), \(parah.span), \(parah.count) ayat")
        .accessibilityAddTraits(.isHeader)
    }
}

/// A number in an eight-pointed star.
struct Medallion: View {
    let number: Int
    /// Only its outline, in gold, for a surah. A parah's is filled.
    var isOutline = false
    /// Smaller, for the rows of a list.
    var isSmall = false
    @ScaledMetric(relativeTo: .headline) private var titleSide = 46.0
    @ScaledMetric(relativeTo: .headline) private var rowSide = 40.0
    private var side: Double { isSmall ? rowSide : titleSide }

    var body: some View {
        ZStack {
            ForEach([0.0, 45], id: \.self) { angle in
                Group {
                    if isOutline { Rectangle().stroke(Palette.gold, lineWidth: 1.3) } else { Rectangle().fill(Palette.greenDeep) }
                }
                .frame(width: side * 0.68, height: side * 0.68)
                .rotationEffect(.degrees(angle))
            }
            if !isOutline { Circle().stroke(Palette.goldOnGreen, lineWidth: 1).frame(width: side * 0.62, height: side * 0.62) }
            Text("\(number)")
                .font((isSmall ? Font.caption : .subheadline).weight(.bold).monospacedDigit())
                .foregroundStyle(isOutline ? Palette.goldDeep : .white)
        }
        .frame(width: side, height: side)
    }
}

private extension View {
    /// Between two green lines, as the titles in a printed mushaf.
    func titleRules() -> some View {
        padding(.vertical, 6)
            .overlay(alignment: .top) { Palette.green.frame(height: 2) }
            .overlay(alignment: .bottom) { Palette.green.frame(height: 2) }
    }
}

/// The title a surah opens with: its number in a star, its name and how many ayat it has, and the Bismillah.
struct FlowingHeader: View {
    let surah: Int
    let text: MushafText
    /// The parah that starts with this surah, where the page is the parah's: its title is in the same frame.
    var parah: Parah?
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue
    @ScaledMetric(relativeTo: .headline) private var side = 46.0

    var body: some View {
        if let chapter = text.chapter(surah) {
            VStack(spacing: 8) {
                VStack(spacing: 6) {
                    if let parah {
                        ParahTitle(parah: parah)
                        Palette.gold.opacity(0.45).frame(height: 1)
                    }
                    HStack(spacing: 10) {
                        Medallion(number: surah, isOutline: true)
                        VStack(spacing: 0) {
                            Text("سورة \(chapter.arabic)")
                                .arabicFont(size: 26, relativeTo: .title2)
                                .foregroundStyle(Palette.green)
                                .lineLimit(1)
                                .minimumScaleFactor(0.7)
                            HStack(spacing: 7) {
                                Text(chapter.name)
                                    .font(.footnote)
                                    .foregroundStyle(Palette.muted)
                                Text(chapter.isMadani ? "مدنية" : "مكية")
                                    // The lines of the Qur'an fonts are too tall for a label, and the system's own font is Nastaliq where the phone knows Urdu.
                                    .font(.custom("GeezaPro", size: 12, relativeTo: .caption))
                                    .foregroundStyle(Palette.goldDeep)
                                    .padding(.horizontal, 9)
                                    .padding(.vertical, 1)
                                    .background(Palette.gold.opacity(0.2), in: .capsule)
                            }
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                            .padding(.bottom, 2)
                        }
                        .frame(maxWidth: .infinity)
                        VStack(spacing: 0) {
                            Text("\(chapter.ayahs)")
                                .font(.subheadline.weight(.bold).monospacedDigit())
                                .foregroundStyle(Palette.ink)
                            Text("ayat")
                                .font(.caption)
                                .foregroundStyle(Palette.muted)
                        }
                        .frame(width: side)
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("Surah \(surah), \(chapter.name), \(chapter.meaning), \(chapter.isMadani ? "Madani" : "Makki"), \(chapter.ayahs) ayat")
                    .accessibilityAddTraits(.isHeader)
                }
                .titleRules()
                // Al-Fatihah has it as its first ayah, and At-Tawbah has none.
                if surah != 1 && surah != 9 {
                    Text(ArabicFont.resolve(arabicFont).bismillah)
                        .arabicFont(size: 24, relativeTo: .title2)
                        .foregroundStyle(Palette.ink)
                        .frame(maxWidth: .infinity)
                }
            }
            .padding(.top, 8)
        }
    }
}

/// The ayah's Arabic, with the glossy highlight behind the word being recited. (Shading behind joined Arabic letters
/// breaks into stripes, so the ayah itself is shaded by its card instead.)
struct FlowingArabic: View {
    let verse: FlowingVerse
    let surah: Int
    /// The word being recited, by its place in the ayah.
    let current: Int?
    @AppStorage("quran.arabicSize") private var arabicSize = 28.0
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue
    @AppStorage(TajweedColour.onKey) private var tajweed = false
    @AppStorage(TajweedProfile.key) private var tajweedProfile = TajweedProfile.tarteel.rawValue
    @AppStorage(FlowingLook.lineHeightKey) private var lineHeight = FlowingLook.standard
    @Environment(\.isReadingAloud) private var isReadingAloud
    @Environment(\.readingSpan) private var span

    private var face: ArabicFont { .resolve(arabicFont) }
    private var colouring: Bool { tajweed && TajweedLetters.covers(face) }
    private func spacing(_ base: CGFloat? = nil) -> CGFloat { FlowingLook.lineSpacing(lineHeight, face: face, size: arabicSize, base: base) }

    /// The ruku that ends with the ayah.
    private var ruku: Ruku? { MushafModel.shared.text.flatMap { text in text.verseIndex(surah: surah, ayah: verse.ayah).flatMap { text.ruku(endingAt: $0) } } }

    var body: some View {
        ayah.accessibilityValue(ruku?.label ?? "")
    }

    @ViewBuilder
    private var ayah: some View {
        if colouring, let text = MushafModel.shared.text, let index = text.verseIndex(surah: surah, ayah: verse.ayah),
           TajweedLetters.shared.word(text.verseFirst[index], face: face) != nil {
            // The Madinah pages' own lettering draws a word in one piece, so the ordinary Madinah font stands in for it.
            TajweedVerseText(words: text.wordRange(index), face: face, size: arabicSize, current: current,
                             look: TajweedLook(profile: tajweedProfile), ruku: ruku, spacing: spacing())
                .accessibilityLabel(verse.arabic)
        } else if face == .madinah {
            MadinahVerseText(verse: verse, size: arabicSize, current: current, ruku: ruku, spacing: spacing(arabicSize * 0.4))
        } else if face == .indopak, let text = MushafModel.shared.text, let index = text.verseIndex(surah: surah, ayah: verse.ayah) {
            // The Indo-Pak mushafs' own spelling, which comes with the app.
            joined(ruku == nil ? text.verseWords(index) : text.verseWords(index).map(Ruku.withoutLetter), current: current, face: face).accessibilityLabel(verse.arabic)
        } else {
            joined(verse.words, current: current, face: face, endSign: true).accessibilityLabel(verse.arabic)
        }
    }

    private func joined(_ words: [String], current: Int?, face: ArabicFont, endSign: Bool = false) -> some View {
        var line = AttributedString(), before = AttributedString(), read = AttributedString()
        for (index, word) in words.enumerated() {
            var part = AttributedString(word)
            if index + 1 == current {
                if isReadingAloud {
                    (before, read, line) = (line, part, AttributedString())
                    part = AttributedString()
                } else { part.foregroundColor = Palette.green }
            } else if isReadingAloud, let current, index + 1 > current, index + 1 < current + span {
                read += line + part // the space before it
                (line, part) = (AttributedString(), AttributedString())
            }
            line += part
            if index < words.count - 1 { line += AttributedString(" ") }
        }
        if endSign {
            var sign = AttributedString(" " + FlowingLook.endSign(verse.ayah))
            sign.font = Font(FlowingLook.endSignFont(arabicSize))
            sign.foregroundColor = Palette.goldDeep
            line += sign
        }
        // Above the ayah's sign: the font's own, or the one put after it.
        let letter = ruku.flatMap { endSign
            ? RukuLetter($0, over: FlowingLook.endSign(verse.ayah), in: FlowingLook.endSignFont(arabicSize), isIndoPak: false, size: arabicSize)
            : RukuLetter($0, over: words.last ?? "", in: face.uiFont(size: arabicSize), isIndoPak: true, size: arabicSize) }
        return Text(before: before, reading: read, after: line)
            .font(face.font(size: arabicSize))
            .foregroundStyle(Palette.ink)
            .arabicLineSpacing(spacing(), face: face, size: arabicSize, ruku: letter)
            .readStarts(isReadingAloud ? words : [])
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .environment(\.layoutDirection, .rightToLeft)
    }
}

/// The surah's Arabic name in the chosen Arabic font, and below it its name in the supporting language with the ayah being read.
private struct FlowingTitle: View {
    let surah: Int
    let chapter: MushafChapter?
    let ayah: Int?
    /// While its card is at the top.
    let parah: Int?
    @AppStorage(SupportLanguage.key) private var language = SupportLanguage.english
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue

    private var name: String {
        switch language {
        case .english: chapter?.name ?? "Surah \(surah)"
        case .urdu: chapter?.urdu ?? "سورۃ \(surah)"
        }
    }

    private var place: String {
        if let parah { return language == .urdu ? "پارہ \(parah) · \(name)" : "Parah \(parah) · \(name)" }
        guard let ayah else { return name }
        return language == .urdu ? "\(name) · آیت \(ayah)" : "\(name) · Ayah \(ayah)"
    }

    var body: some View {
        VStack(spacing: 0) {
            // Fixed sizes: the bar does not grow with the text size.
            if let chapter {
                // The fonts differ in how tall their lines are, so the line has a height of its own.
                Text(ArabicFont.resolve(arabicFont).styled(chapter.arabic, size: 22)).fixedSize().frame(height: 27)
            }
            Text(place)
                .font(.system(size: language == .urdu ? 14 : 12))
                .urdu(language == .urdu)
                .foregroundStyle(Palette.muted)
                .environment(\.layoutDirection, language == .urdu ? .rightToLeft : .leftToRight)
        }
        .lineLimit(1)
        .fixedSize()
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

private struct TrailingIconLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 6) {
            configuration.title
            configuration.icon
        }
    }
}
