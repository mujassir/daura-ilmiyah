import AVFoundation
import SwiftUI

struct QuranListView: View {
    @State private var chapters: [QuranChapterDTO] = []
    @State private var query = ""
    @State private var error: String?
    @State private var loading = true
    @ChosenQuranList private var tab
    @State private var searching = false

    @IndoPakParahs private var indoPak

    private var parahs: [Parah] { Parah.all(matching: query, indoPak: indoPak) }

    private var filtered: [QuranChapterDTO] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty, let search = SurahSearch.shared else { return chapters }
        let listed = Dictionary(chapters.map { ($0.id, $0) }) { first, _ in first }
        return search.find(q).compactMap { listed[$0] }
    }

    var body: some View {
        List {
            if query.isEmpty {
                Section {
                    ForEach(MushafKind.allCases) { kind in
                        NavigationLink { MushafReaderView(kind: kind) } label: {
                            let saved = UserDefaults.standard.integer(forKey: kind.pageKey)
                            FeatureRow(title: kind.title,
                                       subtitle: saved > 1 ? "Continue from page \(saved)" : kind.detail,
                                       symbol: kind.symbol, tint: kind.tint)
                        }
                    }
                }
            }
            Section {
                switch tab {
                case .surah: surahRows
                case .parah: parahRows
                }
            } header: {
                QuranListPicker(tab: $tab)
                    .textCase(nil)
                    // A header is otherwise read as one heading, which hides the two tabs.
                    .accessibilityElement(children: .contain)
                    .accessibilityRemoveTraits(.isHeader)
                    .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 12, trailing: 0))
            }
        }
        .listStyle(.insetGrouped)
        .overlay {
            if !query.isEmpty && (tab == .surah ? filtered.isEmpty && !chapters.isEmpty : parahs.isEmpty && MushafModel.shared.text != nil) {
                ContentUnavailableView.search(text: query)
            }
        }
        .dauraScreen()
        .navigationTitle("Qur'an")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if !searching {
                    Button("Scan a Page", systemImage: "text.viewfinder") { AyahScan.shared.asked = .camera }
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                if !searching {
                    Button("Search", systemImage: "magnifyingglass") {
                        _tab.searchStarted()
                        searching = true
                    }
                }
            }
        }
        .modifier(SearchWhenAsked(query: $query, isSearching: $searching, prompt: tab.prompt))
        .onChange(of: searching) { _, isOn in if !isOn { _tab.searchEnded() } }
        .task { await MushafModel.shared.loadText() }
        .navigationDestination(item: Bindable(SiriRoute.shared).surah) { FlowingReaderView(startSurah: $0) }
        .task { if chapters.isEmpty { await load() } }
        .refreshable { await load() }
    }

    // Only the list of surahs needs internet; the mushafs and the parahs work without it.
    @ViewBuilder private var surahRows: some View {
        if chapters.isEmpty {
            if let error, !loading {
                VStack(alignment: .leading, spacing: 10) {
                    Label("The surahs could not be loaded", systemImage: "wifi.slash").font(.headline)
                    Text(error).font(.subheadline).foregroundStyle(Palette.muted)
                    Button("Try Again") { Task { await load() } }.buttonStyle(.bordered)
                }
                .padding(.vertical, 4)
            } else {
                ProgressView().frame(maxWidth: .infinity).padding(.vertical, 12)
            }
        }
        ForEach(filtered) { chapter in
            NavigationLink { FlowingReaderView(startSurah: chapter.id) } label: {
                SurahRow(chapter: chapter)
            }
        }
    }

    @ViewBuilder private var parahRows: some View {
        if MushafModel.shared.text == nil {
            ProgressView().frame(maxWidth: .infinity).padding(.vertical, 12)
        }
        ForEach(parahs) { parah in
            NavigationLink { parah.reader } label: { ParahRow(parah: parah) }
        }
    }

    private func load() async {
        loading = true
        do {
            chapters = try await QuranAPI.chapters()
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
        loading = false
    }
}

/// A search field that is there only while searching: the search button opens it, so pulling the list down does not.
struct SearchWhenAsked: ViewModifier {
    @Binding var query: String
    @Binding var isSearching: Bool
    let prompt: String
    /// The field has the keyboard, which it can only take once it is there.
    @State private var presented = false

    func body(content: Content) -> some View {
        if isSearching {
            content
                .searchable(text: $query, isPresented: $presented, prompt: prompt)
                .onAppear { presented = true }
                .onChange(of: presented) { _, shown in
                    guard !shown else { return }
                    query = ""
                    isSearching = false
                }
        } else {
            content
        }
    }
}

/// The two ways the Qur'an tab lists where to start reading.
enum QuranListTab: String {
    case surah, parah

    /// Readers of Indo-Pak mushafs go by parah first.
    static func inOrder(indoPak: Bool) -> [QuranListTab] { indoPak ? [.parah, .surah] : [.surah, .parah] }

    var title: String { self == .surah ? "Surah" : "Parah (Juz)" }
    var prompt: String { self == .surah ? "Surah name or number" : "Parah number or surah name" }
}

/// The tab last chosen, kept for the next time; until one is, the first of the two.
@propertyWrapper @MainActor
struct ChosenQuranList: DynamicProperty {
    @AppStorage("quran.list") private var chosen: QuranListTab?
    /// What a search shows, which is not a choice to keep.
    @State private var searched: QuranListTab?
    @IndoPakParahs private var indoPak

    var wrappedValue: QuranListTab { searched ?? chosen ?? QuranListTab.inOrder(indoPak: indoPak)[0] }
    var projectedValue: Binding<QuranListTab> {
        Binding(get: { wrappedValue }, set: { chosen = $0; searched = nil })
    }

    /// A search starts with the surahs, what is mostly looked for; Parah is still a tap away.
    func searchStarted() { searched = .surah }
    func searchEnded() { searched = nil }
}

struct QuranListPicker: View {
    @Binding var tab: QuranListTab
    @IndoPakParahs private var indoPak

    var body: some View {
        Picker("List by", selection: $tab) {
            ForEach(QuranListTab.inOrder(indoPak: indoPak), id: \.self) { Text($0.title) }
        }
        .pickerStyle(.segmented)
    }
}

/// Whether the parahs start where Indo-Pak mushafs start them: with the Indo-Pak font, or Urdu as the supporting language.
@propertyWrapper @MainActor
struct IndoPakParahs: DynamicProperty {
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue
    @AppStorage(SupportLanguage.key) private var language = SupportLanguage.english
    var wrappedValue: Bool { ArabicFont.resolve(arabicFont) == .indopak || language == .urdu }
}

/// One of the 30 parts of the Qur'an, and the ayah it starts at.
struct Parah: Identifiable {
    let id: Int
    let surah: MushafChapter
    let ayah: Int
    /// The surah and the ayah it ends at, and how many ayat it has.
    let lastSurah: MushafChapter
    let lastAyah: Int
    let count: Int

    var title: String { "Parah \(id)" }
    /// What it is called, after the words it starts with in Indo-Pak mushafs.
    var name: String { Self.names[id - 1] }
    private static let names = [
        "الم", "سيقول", "تلك الرسل", "لن تنالوا", "والمحصنات", "لا يحب الله",
        "وإذا سمعوا", "ولو أننا", "قال الملأ", "واعلموا", "يعتذرون", "وما من دابة",
        "وما أبرئ", "ربما", "سبحان الذي", "قال ألم", "اقترب", "قد أفلح",
        "وقال الذين", "أمن خلق", "اتل ما أوحي", "ومن يقنت", "وما لي", "فمن أظلم",
        "إليه يرد", "حم", "قال فما خطبكم", "قد سمع الله", "تبارك الذي", "عم",
    ]
    /// Such as "Ali 'Imran 92 – An-Nisa 23".
    var span: String {
        lastSurah.id == surah.id ? "\(surah.name) \(ayah)–\(lastAyah)" : "\(surah.name) \(ayah) – \(lastSurah.name) \(lastAyah)"
    }

    /// From the bundled text; empty until it has loaded.
    @MainActor static func all(matching query: String, indoPak: Bool) -> [Parah] {
        guard let text = MushafModel.shared.text else { return [] }
        let items = text.parahs(indoPak: indoPak)
        let starts = items.map { text.verseIndex(surah: $0.surah, ayah: $0.ayah) ?? 0 } + [text.verseSurah.count]
        let all = items.enumerated().compactMap { index, item -> Parah? in
            let last = starts[index + 1] - 1
            guard let surah = text.chapter(item.surah), let lastSurah = text.chapter(text.verseSurah[last]) else { return nil }
            return Parah(id: item.juz, surah: surah, ayah: item.ayah, lastSurah: lastSurah, lastAyah: text.verseAyah[last], count: last - starts[index] + 1)
        }
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return all }
        if let number = Int(q) { return all.filter { $0.id == number } }
        // First, or a guess at a misspelled name would find Baraah for "Parah".
        let named = all.filter { parah in
            [parah.title, "Juz \(parah.id)"].contains { $0.localizedCaseInsensitiveCompare(q) == .orderedSame }
        }
        guard named.isEmpty else { return named }
        let surahs = Set(SurahSearch.shared?.find(q) ?? [])
        return all.filter { surahs.contains($0.surah.id) }
    }

    /// A page of its own, which begins with the parah's card.
    @MainActor var reader: some View { FlowingReaderView(parah: self) }
}

struct ParahRow: View {
    let parah: Parah

    var body: some View {
        HStack(spacing: 14) {
            Medallion(number: parah.id, isOutline: true, isSmall: true)
            VStack(alignment: .leading, spacing: 2) {
                Text(parah.title).font(.body.weight(.semibold))
                Text("\(parah.surah.name) · Ayah \(parah.ayah)")
                    .font(.footnote)
                    .foregroundStyle(Palette.muted)
            }
            Spacer(minLength: 8)
            Text(parah.surah.arabic)
                .arabicFont(size: 21, relativeTo: .title3)
                .foregroundStyle(Palette.green)
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .combine)
    }
}

struct SurahRow: View {
    let chapter: QuranChapterDTO

    var body: some View {
        HStack(spacing: 14) {
            Medallion(number: chapter.id, isOutline: true, isSmall: true)
            VStack(alignment: .leading, spacing: 2) {
                Text(chapter.nameSimple).font(.body.weight(.semibold))
                Text("\(chapter.revelationPlace.capitalized) · \(chapter.versesCount) ayat")
                    .font(.footnote)
                    .foregroundStyle(Palette.muted)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 2) {
                Text(chapter.nameArabic)
                    .arabicFont(size: 21, relativeTo: .title3)
                    .foregroundStyle(Palette.green)
                Text(chapter.translatedName)
                    .font(.caption2)
                    .foregroundStyle(Palette.muted)
                    .lineLimit(1)
            }
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .combine)
    }
}

/// Practice screens that can be opened from a Qur'an reader.
enum QuranPractice: String, Codable, Hashable, Identifiable {
    case nazra, hifz
    var id: Self { self }

    @ViewBuilder var screen: some View {
        switch self {
        case .nazra: NazraView(practising: true)
        case .hifz: HifzView(practising: true)
        }
    }
}

/// The ⋯ menu at the top of a Qur'an reader: its own actions, and the practice screens.
struct QuranMoreMenu: View {
    let title: String
    let symbol: String
    /// The surah being read, which the practice screen opens at.
    let surah: Int?
    /// The reader can colour the letters by their tajweed.
    var hasTajweed = false
    /// Opens the list of surahs, juz and bookmarks, in a mushaf.
    var showIndex: (() -> Void)?
    let action: () -> Void
    let open: (QuranPractice) -> Void
    @AppStorage(TajweedColour.onKey) private var tajweed = false
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue

    private func practise(_ screen: QuranPractice) {
        // Nazra and Hifz both start from the last surah practised.
        if let surah, (1...114).contains(surah) { UserDefaults.standard.set(surah, forKey: "recite.lastSurah") }
        open(screen)
    }

    var body: some View {
        Menu {
            if let showIndex { Button(action: showIndex) { Label("Surahs, Juz and Bookmarks", systemImage: "list.bullet") } }
            Button(action: action) { Label(title, systemImage: symbol) }
            if hasTajweed {
                let covered = TajweedLetters.covers(.resolve(arabicFont))
                Toggle(isOn: covered ? $tajweed : .constant(false)) {
                    Label("Tajweed Colours", systemImage: "paintpalette")
                    if !covered { Text("Not in this Arabic font") }
                }
                .disabled(!covered)
            }
            let places = ChildStore.shared.places
            if places.contains(where: { $0 != .qaida }) {
                Section("Practice") {
                    if places.contains(.nazra) {
                        Button { practise(.nazra) } label: { Label("Nazra Quran", systemImage: "mic.fill") }
                    }
                    if places.contains(.hifz) {
                        Button { practise(.hifz) } label: { Label("Practice Hifz", systemImage: "brain.head.profile.fill") }
                    }
                }
            }
        } label: {
            Image(systemName: "ellipsis")
        }
        .accessibilityLabel("More")
    }
}
