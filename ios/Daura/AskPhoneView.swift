import SwiftUI

// Search on iPhone: it opens ready to type, with a microphone over the keyboard to hold and speak.
// What is searched, and how, is AskModel, the same as on iPad.

struct AskPhoneView: View {
    @State private var model = AskModel()
    @State private var listener = AskListener()
    /// What is in the field: what is being typed, or the question of the results.
    @State private var question = ""
    @State private var open: AskPlace?
    @State private var openHadith: HadithSpot?
    @State private var openScreen: AskScreen?
    @State private var books = HadithLibrary.shared
    @State private var asksPermission = false
    /// The screens of Daura that the question on screen names.
    @State private var screens: [AskScreen.Match] = []
    /// A question that is a screen's name and nothing else. It is not searched for.
    @State private var named = ""
    @State private var hasOpened = false
    /// A finger is on the mic. Not so when VoiceOver started it.
    @State private var isHolding = false
    /// The finger has slid away from the mic: letting go sends nothing.
    @State private var cancels = false
    /// A few words over the mic, for a moment.
    @State private var hint: String?
    /// The last question that was spoken.
    @State private var spoken: AskListener.Spoken?
    @AppStorage(AskPermission.key) private var permission = AskPermission.notAsked
    /// The question about the AI has been answered once, so its switch need not ask again.
    @AppStorage("ask.answered") private var answered = false
    @AppStorage(RecentSearches.key) private var recent = ""
    /// The language to listen in; empty finds it out.
    @AppStorage("ask.speaks") private var speaks = ""
    @FocusState private var typing: Bool

    private var isChild: Bool { Family.isChildDevice }
    private var hasAI: Bool { !isChild && AskService.address != nil }
    /// On until someone turns it off. The first question still asks before anything is sent.
    private var usesAI: Bool { hasAI && permission != .declined }
    private var clean: String { Self.clean(question) }
    private static func clean(_ text: String) -> String { String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(AskService.longest)) }
    /// The question whose results are shown.
    private var asked: String { named.isEmpty ? model.asked : named }
    /// The AI is told of the question on screen, so the next one can be about it.
    private var canFollowUp: Bool { usesAI && !model.asked.isEmpty && named.isEmpty }
    private var isWriting: Bool { typing || (!clean.isEmpty && clean != asked) }

    var body: some View {
        Group {
            if asksPermission {
                waiting
            } else {
                search
            }
        }
        .toolbar { bar }
        .toolbar(removing: .title)
        .navigationTitle("Search")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .navigationDestination(item: $open) { place in
            if let library = model.library { AskPlaceView(place: place, library: library) }
        }
        .navigationDestination(item: $openHadith) { HadithChapterView(spot: $0) }
        .navigationDestination(item: $openScreen) { $0.destination }
        .sheet(isPresented: $asksPermission) {
            AskFirstSheet { allowed in
                permission = allowed ? .allowed : .declined
                answered = true
                asksPermission = false
                search(ai: allowed)
            }
        }
        .task { await model.load() }
        .task {
            listener.warmUp()
            await listener.findLanguages()
        }
        .task {
            guard !hasOpened else { return }
            hasOpened = true
            // The field takes the keyboard only once the screen is there.
            try? await Task.sleep(for: .milliseconds(150))
            typing = true
        }
        .task(id: hint) {
            guard hint != nil else { return }
            try? await Task.sleep(for: .seconds(2.5))
            if !Task.isCancelled { withAnimation { hint = nil } }
        }
        // Books that are here already are opened; they are only downloaded when someone asks for them.
        .onAppear { if !isChild, HadithLibrary.isDownloaded { books.prepare() } }
        .onReceive(MicrophoneTrouble.publisher) { listener.close() }
        .onDisappear { listener.close() }
        .sensoryFeedback(trigger: listener.phase) { _, now in now == .listening ? .impact : now == .heard ? .stop : nil }
        .sensoryFeedback(.selection, trigger: cancels)
        .alert("Ask by Voice", isPresented: Binding(get: { listener.error != nil }, set: { if !$0 { listener.error = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(listener.error ?? "") }
    }

    // MARK: The bar

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        if #available(iOS 26.0, *) {
            ToolbarItem(placement: .topBarLeading) { title }.sharedBackgroundVisibility(.hidden)
            if hasAI { ToolbarItem(placement: .topBarTrailing) { aiSwitch }.sharedBackgroundVisibility(.hidden) }
        } else {
            ToolbarItem(placement: .topBarLeading) { title }
            if hasAI { ToolbarItem(placement: .topBarTrailing) { aiSwitch } }
        }
    }

    private var title: some View {
        Text("Search")
            .font(.title2.weight(.bold))
            .foregroundStyle(Palette.ink)
            .fixedSize()
            .accessibilityAddTraits(.isHeader)
    }

    private var aiSwitch: some View {
        HStack(spacing: 8) {
            HStack(spacing: 5) {
                Image(systemName: "sparkles").foregroundStyle(usesAI ? Palette.green : Palette.muted)
                Text("AI").foregroundStyle(Palette.ink)
            }
            .font(.subheadline.weight(.semibold))
            .accessibilityHidden(true)
            Toggle("Use AI", isOn: Binding(get: { usesAI }, set: turnAI))
                .labelsHidden()
                .toggleStyle(.switch) // a toolbar draws it as a button otherwise
                .tint(Palette.green)
        }
        .fixedSize()
    }

    private func turnAI(_ on: Bool) {
        if on {
            permission = answered ? .allowed : .notAsked
        } else {
            if permission == .allowed { answered = true }
            permission = .declined
        }
        // Results found the other way are not left under the switch.
        if !asked.isEmpty { startOver() }
    }

    // MARK: Asking

    private func submit() {
        typing = false
        question = clean
        guard !clean.isEmpty else { return }
        if hasAI, permission == .notAsked, !(AskScreen.find(clean, typing: false).contains(where: \.isWhole)) { asksPermission = true } else { search(ai: usesAI) }
    }

    private func ask(_ text: String) {
        question = text
        submit()
    }

    private func search(ai: Bool) {
        let text = clean
        guard !text.isEmpty else { return }
        listener.forget()
        if !isChild { recent = RecentSearches.adding(text, to: recent) }
        screens = AskScreen.find(text, typing: false)
        if screens.contains(where: \.isWhole) {
            named = text
        } else {
            named = ""
            model.search(text, ai: ai)
        }
    }

    private func startOver() {
        listener.stop()
        listener.forget()
        (question, named, screens) = ("", "", [])
        model.clear()
    }

    // MARK: Holding the mic

    private func press() {
        // The words of the last hold are still coming.
        guard listener.phase != .heard else { return }
        hint = nil
        guard AskListener.isAllowed else {
            Task { if await listener.askLeave() { withAnimation { hint = holdHint } } }
            return
        }
        isHolding = true
        listen()
    }

    private func release(after held: TimeInterval) {
        guard isHolding else { return }
        isHolding = false
        // A tap, not a hold.
        if held < 0.35 {
            listener.stop()
            withAnimation { hint = holdHint }
        } else {
            listener.finish()
        }
    }

    private func cancel() {
        isHolding = false
        // Once let go, the question is on its way.
        if listener.phase == .listening { listener.stop() }
    }

    /// For VoiceOver and others that cannot hold: once to start, and again to send.
    private func toggle() {
        guard AskListener.isAllowed else { return press() }
        if listener.phase == .listening { listener.finish() } else if listener.phase == .idle { listen() }
    }

    private func listen() {
        let language = AskListener.Language(rawValue: speaks).flatMap { listener.languages.contains($0) ? $0 : nil }
        listener.start(language) { said in
            spoken = said
            ask(said.text)
        }
    }

    private var holdHint: String { "Hold the mic while you speak" }

    // MARK: Search

    private var search: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                field
                if listener.isOn {
                    listening
                } else {
                    if listener.heardNothing || listener.wasTooSoon { nothingHeard }
                    if isWriting, !clean.isEmpty {
                        suggestions
                    } else if !asked.isEmpty, !typing {
                        results
                    } else {
                        start
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 20)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollDismissesKeyboard(.interactively)
        .dauraScreen()
        .safeAreaInset(edge: .bottom, spacing: 0) { micBar }
    }

    private var field: some View {
        HStack(spacing: 8) {
            Image(systemName: listener.isOn ? "mic" : "magnifyingglass")
                .foregroundStyle(cancels ? QuizLook.red : typing || listener.isOn ? Palette.green : Palette.muted)
                .accessibilityHidden(true)
            TextField(prompt, text: $question)
                .focused($typing)
                .submitLabel(.search)
                .onSubmit(submit)
                .environment(\.layoutDirection, AskText.isRightToLeft(question) ? .rightToLeft : .leftToRight)
                .script(of: question)
                .frame(maxHeight: .infinity)
                // It keeps the keyboard, and what was typed, while the words that are heard are shown in its place.
                .opacity(listener.isOn ? 0 : 1)
                .accessibilityHidden(listener.isOn)
                .overlay { if listener.isOn { heardSoFar } }
            if !question.isEmpty, !listener.isOn {
                Button {
                    // While writing it empties the field; over results it goes back to the start.
                    if typing { question = "" } else { startOver() }
                } label: { Image(systemName: "xmark").font(.subheadline.weight(.medium)).foregroundStyle(Palette.muted).frame(width: 36, height: 44).contentShape(Rectangle()) }
                    .accessibilityLabel("Clear")
            }
        }
        .font(.body)
        .buttonStyle(.plain)
        .padding(.leading, 16)
        .padding(.trailing, 8)
        .frame(minHeight: 52)
        .fixedSize(horizontal: false, vertical: true)
        .background(Palette.card, in: Capsule())
        .overlay(Capsule().strokeBorder(cancels ? QuizLook.red : typing || listener.isOn ? Palette.green : Palette.line, lineWidth: typing || listener.isOn ? 2 : 1))
        .contentShape(Capsule())
        .onTapGesture { typing = true }
    }

    private var heardSoFar: some View {
        Text(listener.text.isEmpty ? (listener.isHearing ? "Speak now" : "") : listener.text)
            .script(of: listener.text)
            .foregroundStyle(listener.text.isEmpty || cancels ? Palette.muted : Palette.ink)
            .lineLimit(1)
            .truncationMode(.head) // the newest words
            .padding(.trailing, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .environment(\.layoutDirection, AskText.isRightToLeft(listener.text) ? .rightToLeft : .leftToRight)
    }

    private var prompt: String {
        if isChild { return "Name of a surah" }
        if canFollowUp { return "Ask a follow-up, or something new" }
        return usesAI ? "Search or type a question" : "Search Daura"
    }

    // MARK: Before a question

    /// Under the empty field.
    @ViewBuilder private var start: some View {
        if !isChild {
            if recent.isEmpty { youCouldAsk } else { allRecents }
        }
        if !usesAI, !isChild {
            Text("Finds screens, surahs and matching words. Nothing is sent to the AI.").font(.footnote).foregroundStyle(Palette.muted).padding(.horizontal, 4)
        }
    }

    private var nothingHeard: some View {
        Label(listener.wasTooSoon ? "The mic was not ready yet. Keep holding, and speak when you see “Speak now”."
              : "Nothing was heard. Hold the mic and try again, or choose your language first.", systemImage: "mic.slash")
            .font(.subheadline)
            .foregroundStyle(Palette.muted)
            .padding(.horizontal, 4)
    }

    // MARK: While the mic is held

    private var listening: some View {
        VStack(spacing: 6) {
            Text(cancels ? "Release to cancel" : listener.phase == .heard ? "Finding your words…" : "Listening")
                .font(.title2.weight(.bold))
                .foregroundStyle(cancels ? QuizLook.red : Palette.ink)
            Text(cancels ? "Nothing is sent" : listener.phase == .heard ? " " : !isHolding ? "Double-tap the mic to send" : usesAI ? "Release to send" : "Release to search")
                .font(.callout)
                .foregroundStyle(Palette.muted)
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(.top, 48)
        .accessibilityElement(children: .combine)
    }

    /// Over the keyboard, or at the bottom without it. The mic is the same view all along, so a hold is never lost.
    private var micBar: some View {
        HStack(spacing: 12) {
            Group {
                if listener.phase == .listening {
                    if cancels { Color.clear } else { AskHeldBar(listener: listener, isHeld: isHolding) }
                } else if listener.phase == .heard {
                    Color.clear
                } else if !asked.isEmpty, !isWriting {
                    followUp
                } else {
                    languages
                }
            }
            .frame(maxWidth: .infinity, minHeight: 56, maxHeight: 56)
            AskHoldMic(isListening: listener.phase == .listening, cancels: $cancels, press: press, release: release, cancel: cancel, toggle: toggle)
        }
        .overlay(alignment: .trailing) {
            if cancels, listener.phase == .listening {
                HStack(spacing: 6) { Text("Slide back to keep"); Image(systemName: "chevron.right") }
                    .font(.subheadline).foregroundStyle(QuizLook.red).allowsHitTesting(false)
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
        .background(listener.phase == .listening ? (cancels ? QuizLook.red : Palette.green).opacity(0.12) : .clear)
        .background(Palette.canvas)
        .overlay(alignment: .top) {
            // Its bottom is on the top of the bar.
            Color.clear.frame(height: 0).overlay(alignment: .bottomTrailing) {
                if let hint {
                    Text(hint)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Palette.canvas)
                        .fixedSize()
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9)
                        .background(Palette.ink, in: Capsule())
                        .padding(.trailing, 20)
                        .padding(.bottom, 2)
                        .transition(.opacity)
                }
            }
            .allowsHitTesting(false)
        }
    }

    private var languages: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                AskChip(title: "Auto", isOn: speaks.isEmpty) { speaks = "" }
                ForEach(listener.languages) { one in
                    AskChip(title: one.ownName, isOn: speaks == one.rawValue) {
                        speaks = one.rawValue
                        listener.prepare(one)
                    }
                    .accessibilityLabel(one.name)
                }
            }
            .frame(maxHeight: .infinity)
        }
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Language you speak")
    }

    private var recentList: [AskRecent] { AskRecent.list(recent, screens: AskScreen.named) }

    /// All of them, each with a button to take it away.
    private var allRecents: some View {
        let list = recentList
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                AskHeading("Recent")
                Spacer()
                Button("Clear All") { withAnimation(.snappy) { recent = "" } }.font(.subheadline.weight(.semibold)).tint(Palette.green)
                    .accessibilityLabel("Clear all recent searches")
            }
            AskRows { ForEach(list) { row($0, isLast: $0 == list.last) } }
        }
        .padding(.top, 4)
    }

    /// A screen opens at once; anything else is searched for again.
    private func row(_ item: AskRecent, isLast: Bool) -> some View {
        let remove = { withAnimation(.snappy) { recent = item.removed(from: recent) } }
        let look: (title: String, symbol: String, tint: Color) = switch item.kind {
        case .screen(let screen): (screen.title, screen.symbol, screen.tint)
        case .ayat: (item.text, "book.fill", Palette.green)
        case .hadith: (item.text, "text.quote", Palette.goldDeep)
        case .other: (item.text, "magnifyingglass", .gray)
        }
        return AskRow(title: look.title, symbol: look.symbol, tint: look.tint, isLast: isLast, isSmall: true, remove: remove) {
            if case .screen(let screen) = item.kind { go(to: screen) } else { ask(item.text) }
        }
        .contextMenu { Button("Remove", systemImage: "trash", role: .destructive, action: remove) }
    }

    private func go(to screen: AskScreen) {
        if !isChild { recent = RecentSearches.adding(screen.title, to: recent) }
        typing = false
        openScreen = screen
    }

    private var youCouldAsk: some View {
        VStack(alignment: .leading, spacing: 10) {
            AskHeading("You could ask")
            AskRows {
                AskRow(title: "Ayat about patience", symbol: "book.fill", tint: Palette.green) { ask("Ayat about patience") }
                AskRow(title: "Hadith about good character", symbol: "text.quote", tint: Palette.goldDeep, isLast: true) { ask("Hadith about good character") }
            }
        }
    }

    // MARK: While typing

    @ViewBuilder private var suggestions: some View {
        let typed = clean
        if !typed.isEmpty {
            let found = AskScreen.find(typed, typing: true)
            if !found.isEmpty { inDaura(found) }
            HStack(spacing: 6) {
                Image(systemName: usesAI ? "sparkles" : "magnifyingglass").font(.subheadline).foregroundStyle(Palette.green).accessibilityHidden(true)
                AskHeading(usesAI ? "Ask AI" : "Search")
            }
            .padding(.top, 4)
            AskRows {
                if !isChild, let subject = AskTopic.subject(typed) {
                    about(subject)
                } else {
                    AskRow(title: typed, symbol: "magnifyingglass", tint: Palette.green, isLast: true, action: submit)
                }
            }
        }
    }

    @ViewBuilder private func about(_ subject: String) -> some View {
        AskRow(title: "Ayat about \(subject)", detail: "Qur’an", symbol: "book.fill", tint: Palette.green) { ask("Ayat about \(subject)") }
        AskRow(title: "Hadith about \(subject)", detail: "The six books", symbol: "text.quote", tint: Palette.goldDeep, isLast: true) { ask("Hadith about \(subject)") }
    }

    @ViewBuilder private func inDaura(_ found: [AskScreen.Match]) -> some View {
        AskHeading("In Daura").padding(.top, 4)
        AskRows {
            ForEach(found) { match in
                AskRow(title: match.screen.title, detail: match.screen.place + (match.other.map { " · also called \($0)" } ?? ""),
                       symbol: match.screen.symbol, tint: match.screen.tint, isLast: match == found.last) {
                    go(to: match.screen)
                }
            }
        }
    }

    // MARK: The first question

    /// Behind the sheet that asks about the AI.
    private var waiting: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(clean).font(.title3.weight(.semibold)).script(of: clean).foregroundStyle(Palette.ink)
                .frame(maxWidth: .infinity, alignment: .leading)
                .environment(\.layoutDirection, AskText.isRightToLeft(clean) ? .rightToLeft : .leftToRight)
            Text("Your question waits until you choose.").font(.subheadline).foregroundStyle(Palette.muted)
            Spacer()
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.canvas.ignoresSafeArea())
    }

    // MARK: Results

    /// Urdu is chosen here, or is the app's supporting language and no other is chosen here.
    private var wantsUrdu: Bool { speaks == AskListener.Language.urdu.rawValue || (speaks.isEmpty && SupportLanguage.current == .urdu) }

    /// The question in Urdu letters, over its results, when it was in Latin ones.
    @ViewBuilder private var inUrdu: some View {
        if wantsUrdu, let urdu = AskRomanUrdu.urdu(asked) {
            Text(urdu)
                .font(.title3.weight(.semibold))
                .urdu()
                .foregroundStyle(Palette.ink)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .environment(\.layoutDirection, .rightToLeft)
                .padding(.horizontal, 4)
                .textSelection(.enabled)
                .accessibilityLabel("Your question in Urdu: \(urdu)")
        }
    }

    /// How a spoken question was heard. When another language was meant, its words are a tap away.
    @ViewBuilder private var heardAs: some View {
        if let spoken, spoken.wasFound, Self.clean(spoken.text) == asked {
            if spoken.others.isEmpty {
                Text("Heard as \(spoken.language.name)").font(.footnote).foregroundStyle(Palette.muted).padding(.horizontal, 4)
            } else {
                Menu {
                    ForEach(AskListener.Language.allCases.filter { spoken.others[$0] != nil }) { one in
                        Button("\(one.name): \(spoken.others[one] ?? "")") { mean(one) }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text("Heard as \(spoken.language.name)")
                        Image(systemName: "chevron.down").font(.caption2.weight(.semibold)).accessibilityHidden(true)
                    }
                    .font(.footnote).foregroundStyle(Palette.muted).padding(.horizontal, 4).frame(minHeight: 32).contentShape(Rectangle())
                }
                .accessibilityHint("Shows what was heard in other languages")
            }
        }
    }

    private func mean(_ one: AskListener.Language) {
        guard var said = spoken, let words = said.others.removeValue(forKey: one) else { return }
        said.others[said.language] = said.text
        (said.language, said.text) = (one, words)
        spoken = said
        ask(words)
    }

    @ViewBuilder private var results: some View {
        heardAs
        inUrdu
        if !screens.isEmpty { inDaura(screens) }
        if !named.isEmpty {
            if !isChild, let subject = AskTopic.subject(named) {
                AskHeading(usesAI ? "Or ask AI" : "Or search").padding(.top, 4)
                AskRows { about(subject) }
            }
        } else if model.searching {
            AskSearching(isChild: isChild).id(model.asked)
        } else {
            if let message { Label(message, systemImage: "info.circle").font(.subheadline).foregroundStyle(Palette.muted) }
            if model.wantsHadith { hadith }
            if let library = model.library {
                ForEach(model.places) { place in
                    Button { open = place } label: { AskResultRow(place: place, library: library, namesSurahOnTop: true) }
                        .buttonStyle(.plain)
                }
            }
            if !model.wantsHadith { hadith }
            hadithBooks
            if model.isEmpty {
                if !model.findingHadith { guidance }
            } else if !isChild, model.note == nil || model.note == .count {
                more
            }
        }
    }

    @ViewBuilder private var more: some View {
        if model.hasMore, !model.findingHadith {
            Button { model.addMore() } label: {
                HStack(spacing: 8) {
                    if model.addingMore { ProgressView() }
                    Text(model.addingMore ? "Finding more places…" : "Show More")
                }
                .font(.body.weight(.semibold))
                .foregroundStyle(Palette.green)
                .frame(maxWidth: .infinity)
                .card(padding: 14, radius: 16)
            }
            .buttonStyle(.plain)
            .disabled(model.addingMore)
        }
        if let trouble = model.trouble { Label(trouble, systemImage: "info.circle").font(.subheadline).foregroundStyle(Palette.muted) }
        if model.hasMore || model.places.count > 5 {
            Text("These are some of the places about this, not all of them.").font(.footnote).foregroundStyle(Palette.muted)
        }
        Text("Check that the result fits your question. For a religious ruling, please ask a scholar.").font(.footnote).foregroundStyle(Palette.muted)
    }

    @ViewBuilder private var hadith: some View {
        if !model.hadith.isEmpty {
            ForEach(model.hadith) { entry in
                Button { openHadith = books.text?.chapter(of: entry.id).map { HadithSpot(chapter: $0, hadith: entry.id) } } label: { AskHadithRow(entry: entry) }
                    .buttonStyle(.plain)
            }
        } else if model.findingHadith {
            HStack(spacing: 10) { ProgressView(); Text("Looking in the hadith books…").font(.subheadline).foregroundStyle(Palette.muted) }
                .frame(maxWidth: .infinity).padding(.vertical, 12)
        }
    }

    /// While the six books cannot be searched yet: a way to get them, or how far they are.
    @ViewBuilder private var hadithBooks: some View {
        if isChild || books.canSearch {
            EmptyView()
        } else if books.text != nil || books.progress != nil {
            HStack(spacing: 10) {
                ProgressView()
                Text(books.text != nil ? "Getting the hadith books ready to search, \(Int((books.indexing ?? 0) * 100))%" : "Downloading the hadith books, \(Int((books.progress ?? 0) * 100))%")
                    .font(.footnote.monospacedDigit()).foregroundStyle(Palette.muted)
            }
        } else {
            Button { books.prepare() } label: {
                Label(books.error ?? "Search hadith too: download the six books (\(HadithLibrary.megabytes) MB)", systemImage: "arrow.down.circle")
                    .font(.subheadline.weight(.semibold)).foregroundStyle(Palette.green).multilineTextAlignment(.leading)
                    .card(padding: 14, radius: 16)
            }
            .buttonStyle(.plain)
        }
    }

    /// Nothing was found: what Daura can help with, and questions to start from.
    @ViewBuilder private var guidance: some View {
        if isChild {
            ContentUnavailableView("Nothing found", systemImage: "magnifyingglass", description: Text("Try the name of a surah."))
        } else if model.note == .broad {
            ContentUnavailableView("That's a big topic", systemImage: "book",
                                   description: Text("Ask AI finds places about one subject at a time. Try one of these, or name your own."))
            youCouldAsk
        } else if model.note == .count {
            ContentUnavailableView("Sorry, I can't count or give statistics", systemImage: "number",
                                   description: Text("Ask AI can only find places in Daura. Name a subject, and it will show you places about it."))
            youCouldAsk
        } else if model.note == .notFound {
            ContentUnavailableView("Sorry, I can't help with that yet", systemImage: "book",
                                   description: Text("Search finds ayat of the Qur'an, hadith, and the screens of Daura. For a religious ruling, please ask a scholar."))
            youCouldAsk
        }
    }

    private var message: String? {
        let found = !model.isEmpty
        return switch model.note {
        case .limit: "You have reached today's limit for Ask AI. " + (found ? "These match your words." : "Please try again tomorrow.")
        case .unreachable: "Ask AI could not be reached. " + (found ? "These match your words." : "Please try again in a little while.")
        case .count where found: "Sorry, Ask AI can't count or give statistics. These are places about your subject."
        case .byWords where !isChild && found: "These match your words."
        default: nil
        }
    }

    private var followUp: some View {
        Button {
            question = ""
            typing = true
        } label: {
            Text(canFollowUp ? "Ask a follow-up" : "Search again")
                .foregroundStyle(Palette.muted)
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                .padding(.horizontal, 20)
                .background(Palette.card, in: Capsule())
                .overlay(Capsule().strokeBorder(Palette.line))
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Holding the mic

/// Next to the mic while it is held: for how long, how loud it is, and the way out.
private struct AskHeldBar: View {
    let listener: AskListener
    var isHeld: Bool
    @State private var since = Date()

    var body: some View {
        HStack(spacing: 10) {
            Text(since, style: .timer).font(.subheadline.monospacedDigit()).fixedSize()
            HStack(spacing: 3) {
                ForEach(Array(listener.levels.enumerated()), id: \.offset) { _, level in
                    Capsule().frame(width: 3, height: 6 + 26 * level)
                }
            }
            .animation(.easeOut(duration: 0.12), value: listener.levels)
            .accessibilityHidden(true)
            Spacer(minLength: 0)
            if isHeld {
                HStack(spacing: 4) { Image(systemName: "chevron.left"); Text("Slide to cancel") }
                    .font(.footnote).foregroundStyle(Palette.muted).lineLimit(1).minimumScaleFactor(0.7).padding(.trailing, 14)
            } else {
                Button("Cancel") { listener.stop() }.font(.subheadline.weight(.semibold)).padding(.trailing, 14)
            }
        }
        .foregroundStyle(Palette.green)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }
}

/// Held to speak and let go to send; slid to the left, letting go sends nothing.
private struct AskHoldMic: View {
    var isListening: Bool
    @Binding var cancels: Bool
    var press: () -> Void
    /// With how long it was held.
    var release: (TimeInterval) -> Void
    var cancel: () -> Void
    /// Without holding.
    var toggle: () -> Void
    /// Goes back to false when the finger is lifted, and also when iOS takes the touch away, as for a call.
    @GestureState private var isDown = false
    @Environment(\.accessibilityReduceMotion) private var calm
    @State private var isHeld = false
    /// By the touch itself: the first use of speech recognition holds the app up, and a tap would look like a hold.
    @State private var since = Date()
    @State private var slide: CGFloat = 0

    /// How far to slide to cancel, and where the mic then waits.
    private static let far: CGFloat = 80, away: CGFloat = 170

    var body: some View {
        let isAway = cancels && isListening
        Image(systemName: isAway ? "trash" : "mic")
            .font(.title2)
            .foregroundStyle(Palette.card)
            .frame(width: 56, height: 56)
            .background(isAway ? QuizLook.red : Palette.green, in: Circle())
            .background {
                if isListening {
                    // Moves at once, also before the first sound.
                    Circle().fill((isAway ? QuizLook.red : Palette.green).opacity(0.25)).padding(-5)
                        .phaseAnimator([false, true]) { ring, isOut in
                            ring.scaleEffect(isOut && !calm ? 1.12 : 1).opacity(isOut ? 0.6 : 1)
                        } animation: { _ in .easeInOut(duration: 0.55) }
                }
            }
            .scaleEffect(isListening && !isAway ? 1.2 : 1, anchor: .bottomTrailing) // the keyboard is under it
            .offset(x: isListening ? (isAway ? -Self.away : slide * 0.6) : 0)
            .animation(.snappy(duration: 0.2), value: isAway)
            .animation(.snappy(duration: 0.2), value: isListening)
            .contentShape(Circle())
            .gesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .global)
                    .updating($isDown) { _, down, _ in down = true }
                    .onChanged { move in
                        if !isHeld {
                            isHeld = true
                            since = move.time
                            press()
                        }
                        slide = min(move.translation.width, 0)
                        cancels = isListening && slide < -Self.far
                    }
                    .onEnded { end in letGo(cancels ? cancel : { release(end.time.timeIntervalSince(since)) }) }
            )
            .onChange(of: isDown) { _, down in
                // After `onEnded`, when there is one.
                if !down { DispatchQueue.main.async { letGo(cancel) } }
            }
            .accessibilityElement()
            .accessibilityAddTraits(.isButton)
            .accessibilityLabel(isListening ? "Stop and send" : "Speak your question")
            .accessibilityHint(isListening ? "" : "Starts listening. Double-tap again to send.")
            .accessibilityAction(.default, toggle)
    }

    private func letGo(_ then: () -> Void) {
        guard isHeld else { return }
        (isHeld, slide, cancels) = (false, 0, false)
        then()
    }
}

// MARK: - The first question

/// Asks, once, whether questions may go to the AI. All that is sent and kept is a tap away.
private struct AskFirstSheet: View {
    var decide: (Bool) -> Void
    @State private var showsAll = false
    @State private var height: CGFloat = 480

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Image(systemName: "sparkles").font(.system(size: 30)).foregroundStyle(Palette.green).accessibilityHidden(true)
                Text("Search with AI?").font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                Text("Your question goes through Daura’s service to Claude, an AI made by Anthropic. It finds the matching places in Daura.")
                Text("**Not sent:** your name, your account, your voice, or anything about your children.")
                Button { withAnimation { showsAll.toggle() } } label: {
                    HStack(spacing: 6) {
                        Text("What is sent and kept")
                        Image(systemName: "chevron.down").font(.footnote.weight(.semibold)).rotationEffect(.degrees(showsAll ? 180 : 0))
                    }
                    .font(.callout.weight(.semibold)).foregroundStyle(Palette.green).frame(minHeight: 44)
                }
                .buttonStyle(.plain)
                .accessibilityValue(showsAll ? "Shown" : "Hidden")
                if showsAll {
                    Text("Your question goes through Daura's service on Cloudflare. Your last two questions and the places found for them go with it, so you can ask a follow-up. So do short pieces of the hadith Daura found on this \(Device.name), for Claude to choose from, and a random number for this \(Device.name), used only to limit how much is asked in a day.")
                    Text("Daura's service does not keep your questions. Anthropic normally deletes them within 30 days. Your recent searches are kept only on this \(Device.name). Please leave out personal details.")
                }
                Button { decide(true) } label: { Text("Allow").fontWeight(.semibold).foregroundStyle(Palette.card).frame(maxWidth: .infinity) }.primaryActionStyle()
                Button { decide(false) } label: { Text("Search Without AI").fontWeight(.semibold).frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle()) }
                    .buttonStyle(.plain).foregroundStyle(Palette.green)
                Text("Asked once. The AI switch changes it at any time.").font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center).frame(maxWidth: .infinity)
            }
            .font(.callout)
            .foregroundStyle(Palette.ink)
            .padding(24)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(Palette.card.ignoresSafeArea())
        .presentationDetents([.height(height)])
        .interactiveDismissDisabled()
    }
}

// MARK: - Pieces

private struct AskHeading: View {
    var title: String
    init(_ title: String) { self.title = title }
    var body: some View {
        Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.muted).padding(.horizontal, 4).accessibilityAddTraits(.isHeader)
    }
}

/// A language to choose.
private struct AskChip: View {
    var title: String
    var isOn: Bool
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .script(of: title)
                .foregroundStyle(isOn ? Palette.card : Palette.ink)
                .padding(.horizontal, 16)
                .frame(minHeight: 44)
                .background(isOn ? Palette.green : Palette.card, in: Capsule())
                .overlay { if !isOn { Capsule().strokeBorder(Palette.line) } }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

/// Rows in one white card.
private struct AskRows<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(spacing: 0) { content }.background(Palette.card, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

private struct AskRow: View {
    var title: String
    var detail: String?
    var symbol: String
    var tint: Color
    var isLast = false
    var isSmall = false
    /// Shows a button that takes the row away.
    var remove: (() -> Void)?
    var action: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            Button(action: action) {
                HStack(spacing: 12) {
                    IconTile(symbol: symbol, tint: tint, size: isSmall ? 30 : 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title).font(.body.weight(isSmall ? .regular : .semibold)).script(of: title).foregroundStyle(Palette.ink).lineLimit(isSmall ? 1 : nil)
                        if let detail { Text(detail).font(.footnote).foregroundStyle(Palette.muted) }
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 8)
                    if remove == nil { Chevron() }
                }
                .padding(.leading, 14)
                .padding(.trailing, remove == nil ? 14 : 0)
                .padding(.vertical, isSmall ? 6 : 8)
                .frame(minHeight: isSmall ? 50 : 60)
                .contentShape(Rectangle())
            }
            if let remove {
                Button(action: remove) {
                    Image(systemName: "xmark").font(.footnote.weight(.semibold)).foregroundStyle(Palette.muted).frame(width: 48, height: 50).contentShape(Rectangle())
                }
                .accessibilityLabel("Remove \(title)")
            }
        }
        .buttonStyle(.plain)
        .overlay(alignment: .bottom) { if !isLast { Rectangle().fill(Palette.line.opacity(0.7)).frame(height: 1).padding(.leading, isSmall ? 56 : 0) } }
    }
}

private extension View {
    /// Urdu in Nastaliq and Arabic in Naskh. Without a name for it, a phone set to Urdu draws Arabic in Nastaliq too.
    func script(of text: String) -> some View {
        typesettingLanguage(.init(languageCode: AskText.isUrdu(text) ? .urdu : .arabic), isEnabled: AskText.isRightToLeft(text))
    }
}

/// What script a question is in.
enum AskText {
    /// Letters Urdu has and Arabic does not.
    private static let urduLetters = Set("ٹڈڑںھہےۓیکگچپژ")
    static func isUrdu(_ text: String) -> Bool { text == "اردو" || text.contains(where: urduLetters.contains) }
    static func isRightToLeft(_ text: String) -> Bool {
        text.unicodeScalars.first { $0.properties.isAlphabetic }.map { (0x0590...0x08FF).contains($0.value) || (0xFB50...0xFEFC).contains($0.value) } ?? false
    }
}
