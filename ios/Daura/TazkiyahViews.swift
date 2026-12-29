import SwiftUI

// The screens of Self Tazkiyah. Its texts are in English, Roman Urdu or Urdu, as in Duas and Hadith; the Arabic is the Qur'an's
// and the hadith's own. Every page is behind the lock, when that is on.

private let book = TazkiyahBook.shared
private var today: String { TazkiyahDay.of(.now) }

/// A text of the book in the chosen language.
private struct Meaning: View {
    var text: DuaText
    var urdu: UrduText.Size
    @AppStorage(TazkiyahLook.meaning) private var meaning: DuaMeaning = .standard

    init(_ text: DuaText, urdu: UrduText.Size = .text) { (self.text, self.urdu) = (text, urdu) }

    var body: some View {
        if meaning == .urdu {
            UrduText(text.ur, size: urdu).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, .rightToLeft)
        } else {
            Text(meaning.of(text)).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

enum TazkiyahLook {
    static let meaning = "tazkiyah.meaning"
    static let welcomed = "tazkiyah.welcomed"

    static func tint(_ level: TazkiyahBook.Level) -> Color {
        switch level.rank {
        case 5, 4: .red
        case 3: .orange
        case 2, 1: Palette.goldDeep
        default: Palette.green
        }
    }

    static func symbol(_ category: String) -> String {
        switch category {
        case "creed": "sparkles"
        case "worship": "figure.stand"
        case "heart": "heart.fill"
        case "tongue": "bubble.left.fill"
        case "chastity": "eye.fill"
        case "family": "house.fill"
        case "trust": "hand.raised.fill"
        case "wealth": "banknote.fill"
        case "society": "person.2.fill"
        default: "leaf.fill"
        }
    }

    static func day(_ day: String) -> String {
        guard let date = TazkiyahDay.date(day) else { return day }
        return Calendar.current.isDateInToday(date) ? "Today" : date.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))
    }
}

private struct LevelBadge: View {
    var entry: TazkiyahBook.Entry
    @AppStorage(TazkiyahLook.meaning) private var meaning: DuaMeaning = .standard

    var body: some View {
        if let level = book.level(entry) {
            Badge(text: meaning.of(level.name), tint: TazkiyahLook.tint(level)).urdu(meaning == .urdu)
        }
    }
}

/// Says on every page that the texts wait for a scholar, for as long as they do.
private struct DraftNote: View {
    var body: some View {
        if !book.reviewed {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange).accessibilityHidden(true)
                Meaning(book.review, urdu: .small)
            }
            .font(.footnote).foregroundStyle(Palette.ink)
            .accessibilityElement(children: .combine)
        }
    }
}

// MARK: - The lock

/// Covers a page while Self Tazkiyah is locked, and in the app switcher.
private struct TazkiyahPage: ViewModifier {
    @AppStorage(TazkiyahStore.lockKey) private var isLockOn = false
    @State private var store = TazkiyahStore.shared
    @State private var isChecking = false
    @Environment(\.scenePhase) private var phase

    private var isLocked: Bool { isLockOn && !store.isUnlocked }

    func body(content: Content) -> some View {
        content
            .privacySensitive()
            // Behind the cover, VoiceOver and touches do not reach the page either.
            .disabled(isLocked)
            .accessibilityHidden(isLocked)
            .overlay {
                if isLocked {
                    VStack(spacing: 20) {
                        Image(systemName: "lock.fill").font(.system(size: 52)).foregroundStyle(Palette.green).accessibilityHidden(true)
                        Text("Your private notes").font(.title2.weight(.bold)).foregroundStyle(Palette.ink)
                        Button(action: check) { Text("Unlock").font(.body.weight(.semibold)).frame(maxWidth: 220, minHeight: 34) }
                            .buttonStyle(.borderedProminent).disabled(isChecking)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Palette.canvas.ignoresSafeArea())
                } else if isLockOn, phase != .active {
                    Palette.canvas.ignoresSafeArea()
                }
            }
            .onChange(of: phase) { _, now in if now == .background { store.isUnlocked = false } }
    }

    private func check() {
        isChecking = true
        Task {
            _ = await store.unlock()
            isChecking = false
            store.open()
        }
    }
}

private extension View {
    func tazkiyahPage() -> some View { dauraScreen().modifier(TazkiyahPage()) }
}

// MARK: - The first page

struct TazkiyahView: View {
    @State private var store = TazkiyahStore.shared
    @State private var query = ""
    @State private var level: String?
    @AppStorage(TazkiyahLook.welcomed) private var welcomed = false
    @AppStorage(TazkiyahStore.lockKey) private var isLockOn = false
    @State private var showsSettings = false
    @State private var confirmsDelete = false

    private var isSearching: Bool { !query.trimmingCharacters(in: .whitespaces).isEmpty || level != nil }

    var body: some View {
        List {
            if !store.isOpen {
                if let problem = store.problem { unreadable(problem) }
            } else if !welcomed {
                welcome
            } else if isSearching {
                results
            } else {
                home
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Self Tazkiyah")
        .modifier(SearchWhen(isOn: store.isOpen && welcomed, query: $query))
        .toolbar {
            if store.isOpen, welcomed, !isLockOn || store.isUnlocked {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Menu {
                        Picker("Level", selection: $level) {
                            Text("All levels").tag(String?.none)
                            ForEach(book.levels) { Text($0.name.en).tag(String?.some($0.id)) }
                        }
                    } label: { Label("Level", systemImage: level == nil ? "line.3.horizontal.decrease.circle" : "line.3.horizontal.decrease.circle.fill") }
                    Button { showsSettings = true } label: { Label("Settings", systemImage: "gearshape") }
                }
            }
        }
        .navigationDestination(isPresented: $showsSettings) { TazkiyahSettings() }
        .tazkiyahPage()
        .confirmationDialog("Delete everything you wrote in Self Tazkiyah?", isPresented: $confirmsDelete, titleVisibility: .visible) {
            Button("Delete Everything", role: .destructive) { store.deleteAll() }
        } message: { Text("This cannot be undone.") }
        .task {
            if isLockOn, !store.isUnlocked { _ = await store.unlock() }
            if !isLockOn || store.isUnlocked { store.open() }
        }
    }

    private func unreadable(_ problem: String) -> some View {
        Section {
            Text(problem)
            Button("Try Again") { store.open() }
            Button("Delete and Start Again", role: .destructive) { confirmsDelete = true }
        }
    }

    @ViewBuilder private var welcome: some View {
        Section {
            VStack(alignment: .leading, spacing: 14) {
                Text("تَزْكِيَةُ النَّفْس").arabicFont(size: 30, relativeTo: .title).foregroundStyle(Palette.goldDeep).frame(maxWidth: .infinity)
                Meaning(book.about)
                point("lock.fill", "What you write stays on this \(Device.name). It is not backed up, synced or sent to anyone.")
                point("person.fill.questionmark", "There is no score and no verdict. Skip anything you prefer not to answer.")
                point("bell.slash.fill", "Reminders are off until you turn them on, and never say what they are about.")
                Button { welcomed = true } label: { Text("Begin").frame(maxWidth: .infinity) }.primaryActionStyle()
            }
            .padding(.vertical, 8)
        }
        Section { LanguagePicker() } header: { Text("Meanings") }
        Section { DraftNote() }
    }

    private func point(_ symbol: String, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Image(systemName: symbol).foregroundStyle(Palette.green).frame(width: 24).accessibilityHidden(true)
            Text(text).font(.subheadline).fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private var results: some View {
        let found = book.find(query, level: level)
        if found.isEmpty {
            Section { Text("Nothing found.").foregroundStyle(Palette.muted) }
        } else {
            if let chosen = book.levels.first(where: { $0.id == level }) { Section { Meaning(chosen.about, urdu: .small).font(.footnote) } }
            Section { ForEach(found) { EntryRow(entry: $0) } }
        }
    }

    @ViewBuilder private var home: some View {
        if let problem = store.problem { Section { Label(problem, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red) } }
        Section("Today") {
            NavigationLink { TazkiyahReview(day: today) } label: {
                FeatureRow(title: "Daily review", subtitle: store.record.reviews[today] == nil ? "Four short questions, a minute or two" : "Written today", symbol: "moon.stars.fill", tint: .indigo)
            }
            NavigationLink { TazkiyahDeeds() } label: {
                let done = store.record.habits[today]?.count ?? 0
                FeatureRow(title: "Good deeds", subtitle: done == 0 ? "Tick what you did today" : "\(done) today", symbol: "checkmark.circle.fill", tint: .teal)
            }
        }
        let working = store.record.working(in: book, today: today)
        if !working.isEmpty {
            Section("Working on") {
                ForEach(working) { entry in
                    NavigationLink { TazkiyahPlan(entry: entry) } label: { WorkingRow(entry: entry, plan: store.record.plans[entry.id]) }
                }
            }
        }
        Section {
            let done = store.record.answered(in: book), all = book.assessed.count
            NavigationLink { TazkiyahQuestions() } label: {
                VStack(alignment: .leading, spacing: 8) {
                    FeatureRow(title: "Look at yourself", subtitle: done == 0 ? "One question at a time. Stop whenever you like" : done == all ? "All looked at. Open it to change an answer" : "\(done) of \(all) looked at",
                               symbol: "person.crop.circle.badge.questionmark.fill", tint: Palette.green)
                    if done > 0, done < all { ProgressView(value: Double(done), total: Double(all)).tint(Palette.green).accessibilityHidden(true) }
                }
            }
            NavigationLink { TazkiyahRepentance() } label: {
                FeatureRow(title: "How to repent", subtitle: "The steps of tawbah", symbol: "arrow.uturn.backward.circle.fill", tint: .orange)
            }
        }
        Section("Learn about") {
            ForEach(book.categories) { category in
                NavigationLink { TazkiyahCategory(category: category) } label: {
                    HStack(spacing: 14) {
                        IconTile(symbol: TazkiyahLook.symbol(category.id), tint: Palette.goldDeep, size: 34)
                        Meaning(category.name, urdu: .small).font(.body.weight(.medium)).foregroundStyle(Palette.ink)
                        Text("\(book.find("", category: category.id).count)").foregroundStyle(Palette.muted)
                    }
                }
            }
            NavigationLink { TazkiyahLevels() } label: {
                FeatureRow(title: "What the levels mean", subtitle: nil, symbol: "chart.bar.fill", tint: .gray)
            }
        }
        Section { DraftNote() }
    }
}

/// Search is only offered where there is something to search.
private struct SearchWhen: ViewModifier {
    var isOn: Bool
    @Binding var query: String
    func body(content: Content) -> some View {
        if isOn { content.searchable(text: $query, prompt: "Backbiting, anger, salah…") } else { content }
    }
}

private struct EntryRow: View {
    var entry: TazkiyahBook.Entry

    var body: some View {
        NavigationLink { TazkiyahEntryView(entry: entry) } label: {
            VStack(alignment: .leading, spacing: 6) {
                Meaning(entry.title, urdu: .small).font(.body.weight(.medium)).foregroundStyle(Palette.ink)
                HStack {
                    LevelBadge(entry: entry)
                    Spacer(minLength: 8)
                    ArabicLabel(entry.ar, size: 17).foregroundStyle(Palette.green).lineLimit(1).minimumScaleFactor(0.7)
                }
            }
            .padding(.vertical, 2)
        }
    }
}

private struct WorkingRow: View {
    var entry: TazkiyahBook.Entry
    var plan: TazkiyahRecord.Plan?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Meaning(entry.title, urdu: .small).font(.body.weight(.medium)).foregroundStyle(Palette.ink)
            if let plan {
                if plan.isDue(on: today) {
                    Label("Time to look at this again", systemImage: "calendar.badge.clock").foregroundStyle(Palette.goldDeep)
                } else {
                    Text(plan.count(.kept, last: 7, today: today) == 0 ? "Since \(TazkiyahLook.day(plan.started))" : "Kept away on \(plan.count(.kept, last: 7, today: today)) of the last 7 days")
                        .foregroundStyle(Palette.muted)
                }
            }
        }
        .font(.footnote)
        .padding(.vertical, 2)
    }
}

private struct TazkiyahCategory: View {
    var category: TazkiyahBook.Named

    var body: some View {
        List {
            Section { ForEach(book.find("", category: category.id)) { EntryRow(entry: $0) } }
            Section { DraftNote() }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(category.name.en)
        .tazkiyahPage()
    }
}

private struct TazkiyahLevels: View {
    var body: some View {
        List {
            ForEach(book.levels) { level in
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        Meaning(level.name, urdu: .title).font(.headline).foregroundStyle(TazkiyahLook.tint(level))
                        Meaning(level.about)
                    }
                    NavigationLink("\(book.find("", level: level.id).count) here") { LevelEntries(level: level) }
                }
            }
            Section { DraftNote() }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Levels")
        .tazkiyahPage()
    }

    private struct LevelEntries: View {
        var level: TazkiyahBook.Level
        var body: some View {
            List { ForEach(book.find("", level: level.id)) { EntryRow(entry: $0) } }
                .listStyle(.insetGrouped).navigationTitle(level.name.en).tazkiyahPage()
        }
    }
}

// MARK: - One practice

private struct TazkiyahEntryView: View {
    var entry: TazkiyahBook.Entry
    @State private var store = TazkiyahStore.shared

    var body: some View {
        List {
            if book.supportFor.contains(entry.id) {
                Section { Meaning(book.support).font(.body.weight(.medium)) } header: { Label("You matter", systemImage: "heart.fill") }
            }
            Section {
                VStack(alignment: .leading, spacing: 12) {
                    ArabicLabel(entry.ar, size: 26, relativeTo: .title2).foregroundStyle(Palette.goldDeep).frame(maxWidth: .infinity)
                    Meaning(entry.title, urdu: .title).font(.title3.weight(.semibold)).foregroundStyle(Palette.ink)
                    // Whoever needs help first is not met with a verdict.
                    if !book.supportFor.contains(entry.id) {
                        LevelBadge(entry: entry)
                        Meaning(entry.ruling, urdu: .small).font(.subheadline).foregroundStyle(Palette.muted)
                    }
                }
                .padding(.vertical, 4)
            }
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    Meaning(entry.question).font(.headline).foregroundStyle(Palette.ink)
                    Meaning(entry.answer)
                }
                if let note = entry.note {
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Image(systemName: "info.circle").foregroundStyle(Palette.green).accessibilityHidden(true)
                        Meaning(note, urdu: .small).font(.subheadline)
                    }
                }
            }
            Section("From the Qur'an") { ForEach(entry.quran, id: \.self) { PassageView(passage: $0) } }
            Section("From the hadith") {
                ForEach(entry.hadith, id: \.self) { HadithEvidence(reference: $0) }
                if let note = entry.hadithNote { Meaning(note, urdu: .small).font(.subheadline).foregroundStyle(Palette.muted) }
            }
            if entry.assess {
                Section {
                    AnswerPicker(entry: entry)
                    NavigationLink { TazkiyahPlan(entry: entry) } label: {
                        Label(store.record.plans[entry.id] == nil ? "Make a private plan" : "Open my plan", systemImage: "list.bullet.clipboard")
                    }
                } header: { Text("Does this apply to you?") } footer: { Text("Only you see this. It stays on this \(Device.name).") }
            } else if entry.level == "creed", let level = book.level(entry) {
                Section { Meaning(level.about, urdu: .small).font(.footnote).foregroundStyle(Palette.muted) }
            }
            Section { NavigationLink("How to repent") { TazkiyahRepentance() } }
            Section { DraftNote() }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(entry.title.en)
        .navigationBarTitleDisplayMode(.inline)
        .tazkiyahPage()
    }
}

/// The four answers. The chosen one again takes it back.
private struct AnswerPicker: View {
    var entry: TazkiyahBook.Entry
    var onAnswer: () -> Void = {}
    @State private var store = TazkiyahStore.shared

    var body: some View {
        ForEach(TazkiyahRecord.Answer.allCases, id: \.self) { answer in
            let isChosen = store.record.answers[entry.id] == answer
            Button {
                store.change { $0.answers[entry.id] = isChosen ? nil : answer }
                if !isChosen { onAnswer() }
            } label: {
                HStack {
                    Text(answer.title).foregroundStyle(Palette.ink)
                    Spacer()
                    if isChosen { Image(systemName: "checkmark").foregroundStyle(Palette.green).fontWeight(.semibold) }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(isChosen ? .isSelected : [])
        }
    }
}

/// Some ayat in Arabic, which comes with the app, and in translation where that is on the device or can be fetched.
private struct PassageView: View {
    var passage: TazkiyahBook.Passage
    @AppStorage(TazkiyahLook.meaning) private var language: DuaMeaning = .standard
    @AppStorage("quran.translation") private var chosen = 20
    @State private var meanings: [Int: String] = [:]
    private var model: MushafModel { .shared }

    /// The reader's own choice where it is in the language of these pages.
    private var translation: QuranTranslation? {
        let own = QuranTranslation.find(chosen)
        return language == .urdu ? (own?.code == "ur" ? own : QuranTranslation.find(234)) : (own?.code == "en" ? own : QuranTranslation.find(20))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let text = model.text {
                Text("\(text.chapter(passage.surah)?.name ?? "") \(passage.numbers)").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                ForEach(passage.from...passage.to, id: \.self) { ayah in
                    if let verse = text.verseIndex(surah: passage.surah, ayah: ayah) {
                        // The words are in the Indo-Pak spelling, which its own font draws.
                        Text(text.verseText(verse)).font(.custom(MushafFont.name, size: 24, relativeTo: .title3)).foregroundStyle(Palette.ink)
                            .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, .rightToLeft)
                        if let meaning = meanings[ayah], !meaning.isEmpty {
                            if language == .urdu {
                                UrduText(meaning, size: .text).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                                    .frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, .rightToLeft)
                            } else {
                                Text(meaning).font(.subheadline).fixedSize(horizontal: false, vertical: true)
                            }
                        }
                    }
                }
                if let translation, !meanings.isEmpty { Text(translation.translator).font(.caption).foregroundStyle(Palette.muted) }
            } else {
                ProgressView()
            }
            if let note = passage.note { Meaning(note, urdu: .small).font(.footnote).foregroundStyle(Palette.muted) }
            NavigationLink("Read in the Qur'an") { FlowingReaderView(startSurah: passage.surah, startAyah: passage.from) }.font(.subheadline)
        }
        .padding(.vertical, 4)
        .task(id: language) {
            MushafFont.register()
            await model.loadText()
            meanings = [:]
            guard let translation else { return }
            for ayah in passage.from...passage.to {
                let meaning = await AskMeaning.of(surah: passage.surah, ayah: ayah, translation: translation.id)
                if Task.isCancelled { return }
                if let meaning { meanings[ayah] = meaning }
            }
        }
    }
}

/// A hadith in full once the six books are on the device; until then its book and number.
private struct HadithEvidence: View {
    var reference: String
    @AppStorage(TazkiyahLook.meaning) private var language: DuaMeaning = .standard
    @State private var library = HadithLibrary.shared
    @State private var entry: HadithEntry?
    @State private var isOpen = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(reference).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                Spacer()
                // The two books of sahih hadith are not graded one by one.
                Badge(text: "Sahih")
            }
            if let entry {
                let urdu = language == .urdu ? entry.hadith.ur : nil
                Group {
                    if !entry.hadith.ar.isEmpty { ArabicVerseText(entry.hadith.ar, size: 21, relativeTo: .title3) }
                    if let urdu {
                        UrduText(urdu, size: .text).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, .rightToLeft)
                        if let source = entry.hadith.us { Text("Urdu: \(source)").font(.caption).foregroundStyle(Palette.muted) }
                    } else {
                        Text(entry.hadith.en).font(.subheadline)
                    }
                }
                .foregroundStyle(Palette.ink)
                .lineLimit(isOpen ? nil : 6)
                Button(isOpen ? "Show Less" : "Show All") { isOpen.toggle() }.font(.subheadline).buttonStyle(.borderless)
            } else if library.text != nil {
                Text("This number was not found in the hadith books.").font(.footnote).foregroundStyle(Palette.muted)
            } else if let progress = library.progress {
                ProgressView(value: progress) { Text("Getting the hadith books").font(.footnote) }.tint(Palette.gold)
            } else if HadithLibrary.isDownloaded {
                ProgressView()
            } else {
                if let error = library.error { Text(error).font(.footnote).foregroundStyle(Palette.muted) }
                Button("Get the Hadith Books to Read It (\(HadithLibrary.megabytes) MB)") { library.prepare() }.font(.subheadline).buttonStyle(.borderless)
            }
        }
        .padding(.vertical, 4)
        .task(id: library.text != nil) {
            if HadithLibrary.isDownloaded { library.prepare() }
            if library.text != nil { entry = await library.find(reference).first }
        }
    }
}

// MARK: - Looking at oneself

private struct TazkiyahQuestions: View {
    @State private var store = TazkiyahStore.shared
    /// The place in the list. nil until it is known where to go on.
    @State private var index: Int?

    var body: some View {
        List {
            if let index, book.assessed.indices.contains(index) {
                let entry = book.assessed[index]
                Section {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("\(index + 1) of \(book.assessed.count)").font(.footnote.monospacedDigit()).foregroundStyle(Palette.muted)
                        Meaning(entry.title, urdu: .title).font(.title3.weight(.semibold)).foregroundStyle(Palette.ink)
                        LevelBadge(entry: entry)
                        Meaning(entry.answer)
                        if let note = entry.note { Meaning(note, urdu: .small).font(.footnote).foregroundStyle(Palette.muted) }
                    }
                    .padding(.vertical, 4)
                    NavigationLink("Read the evidence first") { TazkiyahEntryView(entry: entry) }
                }
                Section("Does this apply to you?") { AnswerPicker(entry: entry) { answered(entry) } }
                switch store.record.answers[entry.id] {
                case .applies:
                    Section {
                        Meaning(book.mercy)
                        NavigationLink(store.record.plans[entry.id] == nil ? "Make a private plan" : "Open my plan") { TazkiyahPlan(entry: entry) }
                    }
                case .unsure:
                    Section { Text("That is fine. Read the evidence, or ask a scholar you trust. Nothing is decided here.") }
                default: EmptyView()
                }
                Section {
                    HStack {
                        Button("Back") { self.index = index - 1 }.disabled(index == 0)
                        Spacer()
                        Button(index + 1 == book.assessed.count ? "Finish" : "Next") { self.index = index + 1 }.fontWeight(.semibold)
                    }
                    .buttonStyle(.borderless)
                }
            } else if index != nil {
                Section {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("You have been through all of them", systemImage: "checkmark.circle.fill").font(.headline).foregroundStyle(Palette.green)
                        Meaning(book.mercy)
                    }
                    Button("Start from the Beginning") { index = 0 }
                }
            }
            Section { DraftNote() }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Look at Yourself")
        .navigationBarTitleDisplayMode(.inline)
        .tazkiyahPage()
        .onAppear { if index == nil { index = store.record.next(in: book).flatMap { book.assessed.firstIndex(of: $0) } ?? 0 } }
    }

    /// Goes on by itself, except where there is something to offer.
    private func answered(_ entry: TazkiyahBook.Entry) {
        guard let answer = store.record.answers[entry.id], answer == .no || answer == .skip, let index else { return }
        self.index = index + 1
    }
}

private struct TazkiyahRepentance: View {
    var body: some View {
        List {
            Section {
                ForEach(Array(book.steps.enumerated()), id: \.element.id) { index, step in
                    HStack(alignment: .firstTextBaseline, spacing: 14) {
                        Text("\(index + 1)").font(.headline.monospacedDigit()).foregroundStyle(Palette.goldDeep).frame(width: 24)
                        Meaning(step.name)
                    }
                }
            } footer: { Meaning(book.mercy, urdu: .small) }
            Section("The rights of others") { Meaning(book.restitution) }
            Section("From the Qur'an") { ForEach(book.tawbahQuran, id: \.self) { PassageView(passage: $0) } }
            Section { DraftNote() }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("How to Repent")
        .tazkiyahPage()
    }
}

// MARK: - A plan

private struct TazkiyahPlan: View {
    var entry: TazkiyahBook.Entry
    @State private var store = TazkiyahStore.shared
    @State private var note = ""
    @State private var picksDate = false
    @State private var date = Date.now
    @State private var confirmsRemove = false
    @State private var remindersBlocked = false

    private var plan: TazkiyahRecord.Plan? { store.record.plans[entry.id] }

    private func change(_ edit: @escaping (inout TazkiyahRecord.Plan) -> Void) {
        store.change { record in
            guard var plan = record.plans[entry.id] else { return }
            edit(&plan)
            record.plans[entry.id] = plan
        }
    }

    var body: some View {
        List {
            Section { Meaning(entry.title, urdu: .title).font(.headline).foregroundStyle(Palette.ink) }
            if let plan { content(plan) } else { start }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("My Plan")
        .navigationBarTitleDisplayMode(.inline)
        .tazkiyahPage()
        .onAppear { note = plan?.note ?? "" }
        .sheet(isPresented: $picksDate) { datePicker }
        .confirmationDialog("Remove this plan and its notes?", isPresented: $confirmsRemove, titleVisibility: .visible) {
            Button("Remove Plan", role: .destructive) { store.change { $0.plans[entry.id] = nil }; note = "" }
        }
        .alert("Notifications are off", isPresented: $remindersBlocked) {
            OpenSettingsButton()
            Button("Not Now", role: .cancel) {}
        } message: { Text("The day is saved and shows here in Daura. To be reminded, allow notifications for Daura in Settings.") }
    }

    private var start: some View {
        Section {
            Text("A plan has the steps of repentance, a private note, a good habit and a day to look at it again. Use only what helps you.").font(.subheadline)
            Button("Start a Plan") { store.change { $0.plans[entry.id] = .init(started: today) } }.fontWeight(.semibold)
        }
    }

    @ViewBuilder private func content(_ plan: TazkiyahRecord.Plan) -> some View {
        if plan.isDue(on: today) {
            Section {
                Label("Time to look at this again", systemImage: "calendar.badge.clock").font(.headline).foregroundStyle(Palette.goldDeep)
                Text("How has it been? Change anything below, then choose the next day.").font(.subheadline)
            }
        }
        Section {
            mark(.kept, "I kept away from it", "checkmark.circle")
            mark(.slipped, "I slipped", "arrow.counterclockwise.circle")
            if plan.days[today] == .slipped { Meaning(book.mercy).foregroundStyle(Palette.green) }
            week(plan)
        } header: { Text("Today") } footer: { Text("Only for you to see how it goes. It is not a score.") }
        Section("Steps of repentance") {
            ForEach(book.steps(for: entry)) { step in
                TickRow(isOn: plan.steps.contains(step.id)) { Meaning(step.name) } onTap: {
                    change { $0.toggle(step: step.id) }
                }
            }
        }
        Section {
            Picker("Does it involve another person’s right?", selection: Binding(get: { plan.right }, set: { right in change { $0.right = right } })) {
                Text("Not answered").tag(TazkiyahRecord.Right?.none)
                ForEach(TazkiyahRecord.Right.allCases, id: \.self) { Text($0.title).tag(TazkiyahRecord.Right?.some($0)) }
            }
            if plan.right == .yes || plan.right == .unsure { Meaning(book.restitution).font(.subheadline) }
        }
        Section {
            TextField("What sets it off? What will you do instead?", text: $note, axis: .vertical).lineLimit(3...10)
                .onChange(of: note) { _, text in if text != self.plan?.note { change { $0.note = text } } }
        } header: { Text("Private note") }
        Section {
            Picker("Good habit instead", selection: Binding(get: { plan.habit }, set: { habit in change { $0.habit = habit } })) {
                Text("None").tag(String?.none)
                ForEach(book.habits.filter { entry.habits.contains($0.id) } + book.habits.filter { !entry.habits.contains($0.id) }) { Text($0.name.en).tag(String?.some($0.id)) }
            }
        } footer: { Text("Tick it each day under Good deeds.") }
        Section {
            if let review = plan.review { LabeledContent("Next", value: TazkiyahLook.day(review)) }
            Button("Tomorrow") { look(again: 1) }
            Button("In 7 days") { look(again: 7) }
            Button("In 30 days") { look(again: 30) }
            Button("Choose a day…") { date = TazkiyahDay.date(TazkiyahDay.add(1, to: today)) ?? .now; picksDate = true }
            if plan.review != nil { Button("No reminder") { set(nil) } }
        } header: { Text("Look at it again") } footer: { if let last = plan.reviewed.last { Text("Last looked at: \(TazkiyahLook.day(last))") } }
        Section { Button("Remove Plan", role: .destructive) { confirmsRemove = true } }
    }

    private func mark(_ mark: TazkiyahRecord.Mark, _ title: String, _ symbol: String) -> some View {
        let isOn = plan?.days[today] == mark
        return Button { store.change { $0.mark(mark, for: entry.id, on: today) } } label: {
            HStack(spacing: 12) {
                Image(systemName: isOn ? "\(symbol).fill" : symbol).font(.title3).foregroundStyle(isOn ? Palette.green : Palette.muted).accessibilityHidden(true)
                Text(title).foregroundStyle(Palette.ink)
                Spacer()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }

    private func week(_ plan: TazkiyahRecord.Plan) -> some View {
        let days = (0..<7).reversed().map { TazkiyahDay.add(-$0, to: today) }
        return HStack {
            ForEach(days, id: \.self) { day in
                VStack(spacing: 6) {
                    Image(systemName: plan.days[day] == .kept ? "checkmark.circle.fill" : plan.days[day] == .slipped ? "arrow.counterclockwise.circle" : "circle.dotted")
                        .foregroundStyle(plan.days[day] == .kept ? Palette.green : plan.days[day] == .slipped ? Palette.goldDeep : Palette.muted)
                    Text(TazkiyahDay.date(day)?.formatted(.dateTime.weekday(.narrow)) ?? "").font(.caption2).foregroundStyle(Palette.muted)
                }
                .frame(maxWidth: .infinity)
            }
        }
        .accessibilityElement()
        .accessibilityLabel("Last 7 days: kept away on \(plan.count(.kept, last: 7, today: today)), slipped on \(plan.count(.slipped, last: 7, today: today))")
    }

    private var datePicker: some View {
        NavigationStack {
            DatePicker("Day", selection: $date, in: (TazkiyahDay.date(TazkiyahDay.add(1, to: today)) ?? .now)..., displayedComponents: .date)
                .datePickerStyle(.graphical).padding()
                .navigationTitle("Look at It Again").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { picksDate = false } }
                    ToolbarItem(placement: .confirmationAction) { Button("Done") { picksDate = false; set(TazkiyahDay.of(date)) } }
                }
        }
        .presentationDetents([.medium, .large])
    }

    private func look(again days: Int) { set(TazkiyahDay.add(days, to: today)) }

    /// Choosing the next day of a plan that was due counts as having looked at it.
    private func set(_ day: String?) {
        let wasDue = plan?.isDue(on: today) == true
        store.change { record in
            if wasDue { record.look(at: entry.id, on: today, next: day) } else { record.plans[entry.id]?.review = day }
        }
        guard day != nil else { return }
        Task {
            if await TazkiyahReminder.allow() { await TazkiyahReminder.renew(store.record) } else { remindersBlocked = true }
        }
    }
}

private struct TickRow<Label: View>: View {
    var isOn: Bool
    @ViewBuilder var label: Label
    var onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 12) {
                Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(isOn ? Palette.green : Palette.muted).accessibilityHidden(true)
                label.foregroundStyle(Palette.ink)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

// MARK: - Every day

private struct TazkiyahDeeds: View {
    @State private var store = TazkiyahStore.shared
    @State private var day = TazkiyahDay.of(.now)

    var body: some View {
        List {
            Section {
                ForEach(book.habits) { habit in
                    TickRow(isOn: store.record.habits[day]?.contains(habit.id) == true) { Meaning(habit.name) } onTap: {
                        store.change { $0.toggle(habit: habit.id, on: day) }
                    }
                }
            } header: { DayStepper(day: $day) } footer: { Text("For everyone, whatever else you are working on. Tick only what you want to keep track of.") }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Good Deeds")
        .tazkiyahPage()
    }
}

private struct TazkiyahReview: View {
    @State var day: String
    @State private var store = TazkiyahStore.shared

    var body: some View {
        List {
            Section {} header: { DayStepper(day: $day) }
            ForEach(book.prompts) { prompt in
                Section {
                    TextField("Write here, or leave it empty", text: Binding(get: { store.record.reviews[day]?[prompt.id] ?? "" }, set: { text in store.change { $0.write(text, for: prompt.id, on: day) } }), axis: .vertical)
                        .lineLimit(2...8)
                        .accessibilityLabel(prompt.name.en)
                } header: { Meaning(prompt.name, urdu: .small).textCase(nil).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink) }
            }
            let earlier = store.record.reviews.keys.filter { $0 != day }.sorted(by: >)
            if !earlier.isEmpty {
                Section("Other days") { ForEach(earlier.prefix(30), id: \.self) { other in Button(TazkiyahLook.day(other)) { day = other } } }
            }
        }
        .listStyle(.insetGrouped)
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle("Daily Review")
        .tazkiyahPage()
    }
}

/// The day shown, and the way to the one before and after it. Not past today.
private struct DayStepper: View {
    @Binding var day: String

    var body: some View {
        HStack {
            Button { day = TazkiyahDay.add(-1, to: day) } label: { Image(systemName: "chevron.left").frame(width: 44, height: 44) }.accessibilityLabel("Day before")
            Spacer()
            Text(TazkiyahLook.day(day)).font(.headline).foregroundStyle(Palette.ink)
            Spacer()
            Button { day = TazkiyahDay.add(1, to: day) } label: { Image(systemName: "chevron.right").frame(width: 44, height: 44) }.accessibilityLabel("Day after").disabled(day >= today)
        }
        .buttonStyle(.borderless)
        .textCase(nil)
    }
}

// MARK: - Settings

private struct LanguagePicker: View {
    @AppStorage(TazkiyahLook.meaning) private var meaning: DuaMeaning = .standard

    var body: some View {
        Picker("Language", selection: $meaning) {
            Text("English").tag(DuaMeaning.english)
            Text("Roman Urdu").tag(DuaMeaning.roman)
            Text("Urdu (اردو)").tag(DuaMeaning.urdu)
        }
    }
}

private struct TazkiyahSettings: View {
    @State private var store = TazkiyahStore.shared
    @State private var choice = TazkiyahReminder.choice
    @State private var isBlocked = false
    @State private var confirmsDelete = false
    @AppStorage(TazkiyahStore.lockKey) private var isLockOn = false

    private var time: Binding<Date> {
        Binding(get: { Calendar.current.date(bySettingHour: choice.time / 60, minute: choice.time % 60, second: 0, of: .now) ?? .now },
                set: { date in
                    let parts = Calendar.current.dateComponents([.hour, .minute], from: date)
                    choice.time = (parts.hour ?? 21) * 60 + (parts.minute ?? 0)
                })
    }

    var body: some View {
        List {
            Section("Meanings") { LanguagePicker() }
            Section {
                Picker("Remind me", selection: $choice.often) { ForEach(TazkiyahReminder.Often.allCases) { Text($0.title).tag($0) } }
                DatePicker("Time", selection: time, displayedComponents: .hourAndMinute)
                if isBlocked {
                    Text("Notifications are off for Daura, so no reminder will come.").font(.footnote).foregroundStyle(.red)
                    OpenSettingsButton()
                }
            } header: { Text("Reminder") } footer: { Text("It only says “\(TazkiyahReminder.body)” The days you choose in a plan use this time too.") }
            Section {
                Toggle("Lock with \(Biometrics.lock)", isOn: Binding(get: { isLockOn }, set: { on in
                    // Asked for both ways: someone else must not turn it off.
                    Task { if await store.unlock() { isLockOn = on } }
                })).tint(Palette.green).disabled(!Biometrics.hasPasscode && !isLockOn)
            } header: { Text("Privacy") } footer: {
                Text("What you write stays on this \(Device.name). It is not in your backup, so it does not move to a new \(Device.name). Export it first if you want to keep it."
                     + (Biometrics.hasPasscode ? "" : " Set a passcode on this \(Device.name) to use the lock."))
            }
            Section {
                ShareLink("Export My Notes", item: store.record.exported(from: book)).disabled(store.record.isEmpty)
                Button("Delete Everything", role: .destructive) { confirmsDelete = true }
            } footer: { Text("The export is a text that anyone you send it to can read.") }
            Section { DraftNote() } footer: { Text("Catalogue version \(book.version)") }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Tazkiyah Settings")
        .navigationBarTitleDisplayMode(.inline)
        .tazkiyahPage()
        .onChange(of: choice) { old, new in
            TazkiyahReminder.choice = new
            Task {
                if new.often == .off { isBlocked = false } else { isBlocked = await TazkiyahReminder.allow() == false }
                await TazkiyahReminder.renew(store.record)
            }
        }
        .confirmationDialog("Delete everything you wrote in Self Tazkiyah?", isPresented: $confirmsDelete, titleVisibility: .visible) {
            Button("Delete Everything", role: .destructive) { store.deleteAll(); choice = TazkiyahReminder.choice }
        } message: { Text("Your answers, plans, notes, good deeds and reviews go. This cannot be undone.") }
    }
}
