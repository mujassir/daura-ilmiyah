import SwiftUI

// After a round: the winners, the player's own report card, and all questions with their lessons.

/// The place in Learn Salah that a question is about.
struct QuizLesson {
    var chapter: SalahChapter
    var topic: SalahTopic?

    init?(chapter: Int?, lesson: String?) {
        // The id may be that of a lesson, or of a passage in one.
        let topic = lesson.flatMap { id in SalahBook.topics.first { $0.id == id } ?? SalahBook.topics.first { $0.passages.contains { $0.id == id } } }
        guard let found = SalahBook.chapters.first(where: { $0.id == topic?.chapter ?? chapter }) else { return nil }
        (self.chapter, self.topic) = (found, topic)
    }

    func name(_ language: SalahLanguage) -> String {
        // Beside English words; Urdu letters would turn the line around.
        let language = language == .urdu ? SalahLanguage.english : language
        return "Chapter \(chapter.id): \((topic?.name ?? chapter.name)[language])"
    }

    var step: QuizStep { topic.map { .lesson($0.id) } ?? .chapter(chapter.id) }
}

struct QuizResultsView: View {
    var round: String
    /// Opened from the list of quizzes.
    var isEarlier = false
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared
    @State private var results: QuizResults?
    @State private var error: String?
    /// The place of a winner, until they go on to the results.
    @State private var winner: Int?
    @State private var attempt = 0
    @State private var asksReport = false
    @State private var news: String?
    /// Why a report did not go out.
    @State private var failed: String?
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        Group {
            if let results {
                if let winner { QuizWinnerView(place: winner) { withAnimation { self.winner = nil } } } else { page(results) }
            } else if let error {
                ContentUnavailableView { Label("The results could not be loaded", systemImage: "wifi.slash") } description: { Text(error) } actions: {
                    Button("Try Again") { self.error = nil; attempt += 1 }.primaryActionStyle().tint(QuizLook.green)
                }
                .dauraScreen()
            } else { LoadingState(text: "Working out the results…").dauraScreen() }
        }
        .navigationTitle(winner == nil ? "Results" : "")
        .task(id: attempt) { await load() }
    }

    private func load() async {
        guard results == nil else { return }
        // Every phone asks when the last answer has been shown, and the server may still be counting.
        for _ in 0..<30 {
            do {
                let new = try await store.results(round)
                // Looking at an old one does not make the last one news again.
                let isLast = !isEarlier || store.next?.lastResults == round
                winner = QuizWinnerView.place(new, isNews: isLast && !store.hasSeen(results: round))
                results = new
                if isLast { store.saw(results: round) }
                await store.refresh() // the next round, to register for
                return
            } catch let failure as QuizError where failure.code == "not_ready" {
                try? await Task.sleep(for: .seconds(Double.random(in: 1...1.6)))
            } catch let failure as QuizError where failure.code == "unauthorized" && !isEarlier {
                return store.close() // to the plain card
            } catch {
                if !Task.isCancelled { self.error = error.localizedDescription }
                return
            }
            if Task.isCancelled { return }
        }
        error = "They are taking longer than usual. Try again in a moment."
    }

    private func page(_ results: QuizResults) -> some View {
        QuizPage(title: "Results") {
            HeroCard {
                VStack(spacing: 14) {
                    let hasWinner = results.winners.contains(where: \.isPrize)
                    Text(hasWinner || results.winners.isEmpty ? "Winners" : "Top players").font(.title3.weight(.bold)).accessibilityAddTraits(.isHeader)
                    // Whoever stands there then did not win: they just played.
                    if !hasWinner { Text(results.nobody).multilineTextAlignment(.center).font(.subheadline).opacity(0.88).padding(.bottom, results.winners.isEmpty ? 8 : 0) }
                    if results.winners.isEmpty {
                        EmptyView()
                    } else if results.winners.count <= 3, !textSize.isAccessibilitySize {
                        QuizPodium(winners: results.winners).padding(.bottom, -20) // it stands on the card's edge
                    } else {
                        list(results.winners)
                    }
                }
                .frame(maxWidth: .infinity)
            }
            // The kept one: its name may have been confirmed since these results came.
            if let certificate = store.certificates.of(results.roundId) { QuizCertificateCard(certificate: certificate) }
            if let me = results.me { report(me, results) }
            if let note = note(results) { Text(note).font(.subheadline).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 6) }
            if !results.winners.isEmpty {
                Button { asksReport = true } label: { Label(news ?? "Report a winner’s name", systemImage: news == nil ? "flag" : "checkmark").font(.footnote.weight(.semibold)).frame(minHeight: 44) }
                    .disabled(news != nil)
                    .confirmationDialog("Which name is not suitable?", isPresented: $asksReport, titleVisibility: .visible) {
                        ForEach(Array(Set(results.winners.map(\.name))).sorted(), id: \.self) { name in Button(name) { tell(name) } }
                    } message: { Text("The organiser will look at it and can remove it.") }
            }
            QuizErrorText(text: failed)
            Text(QuizLook.organiser).font(.footnote).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4)
        } foot: {
            if !results.review.isEmpty { QuizButton("See all answers") { path.append(.review(results)) } }
        }
    }

    private func list(_ winners: [QuizResults.Winner]) -> some View {
        VStack(spacing: 10) {
            ForEach(Array(winners.sorted { $0.place < $1.place }.enumerated()), id: \.offset) { _, winner in
                HStack(spacing: 12) {
                    Image(systemName: "trophy.fill").foregroundStyle(QuizPodium.colour(winner.place)).accessibilityHidden(true)
                    VStack(alignment: .leading) {
                        Text("\(quizOrdinal(winner.place)): \(winner.name)").font(.headline)
                        Text(winner.isPrize ? "\(winner.points) points" : "\(winner.points) points · Just playing").font(.subheadline).opacity(0.88)
                    }
                    Spacer(minLength: 0)
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func report(_ me: QuizResults.Me, _ results: QuizResults) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Your report card").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.muted)
            VStack(alignment: .leading, spacing: 2) {
                Text(results.place.map { "\(quizOrdinal($0)) place" } ?? "\(me.points) points").font(.title.weight(.bold)).foregroundStyle(Palette.green)
                Text(results.place != nil ? "\(results.prizePlayers.map { "of \($0) player\($0 == 1 ? "" : "s") in the prize round" } ?? "in the prize round"), with \(me.points) points" : "\(me.points > 0 ? "Well played" : "Thank you for playing"), \(me.name)").foregroundStyle(Palette.ink)
                if let late = results.lateness { Text("\(late): \(me.right) of \(me.total) right").font(.subheadline).foregroundStyle(Palette.muted) }
            }
            Divider()
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12)) : AnyLayout(HStackLayout(alignment: .top))
            layout {
                fact("\(me.right)", "right")
                // Without the answers nobody knows which of them it was.
                if !results.review.isEmpty {
                    fact("\(results.wrong)", "wrong")
                    fact("\(results.missed)", "missed")
                }
                if let time = me.averageMs { fact(String(format: "%.1f s", time / 1000), "average time", spoken: String(format: "%.1f seconds average time", time / 1000)) }
            }
            QuizShareButton(results: results).padding(.top, 4)
        }
        .card()
    }

    private func fact(_ value: String, _ name: String, spoken: String? = nil) -> some View {
        VStack(spacing: 2) {
            Text(value).font(.title3.weight(.bold).monospacedDigit()).foregroundStyle(Palette.ink)
            Text(name).font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken ?? "\(value) \(name)")
    }

    private func note(_ results: QuizResults) -> String? {
        guard let me = results.me else { return "You did not play this time." }
        if let place = results.place { return place <= 3 ? "Well done! The organiser writes to the winners at the email they enrolled with." : nil }
        if me.enrolled { return nil }
        return me.registered ? "You were enrolled but not approved for the prize round this time, so this score has no place."
            : "You joined just to play, so this score has no place. Enroll with your email to be considered for the prize in a later quiz."
    }

    private func tell(_ name: String) {
        Task {
            failed = nil
            do {
                try await store.report(name, round: round)
                news = "Thank you. The organiser will look at it."
            } catch { failed = error.localizedDescription }
        }
    }
}

struct QuizPodium: View {
    var winners: [QuizResults.Winner]

    static func colour(_ place: Int) -> Color {
        switch place {
        case 1: Palette.goldOnGreen
        case 2: Color(red: 0.79, green: 0.81, blue: 0.83)
        default: Color(red: 0.85, green: 0.62, blue: 0.45)
        }
    }

    /// The first in the middle, the second before them.
    private var columns: [QuizResults.Winner] {
        let sorted = winners.sorted { $0.place < $1.place }
        return sorted.count < 2 ? sorted : [sorted[1], sorted[0]] + sorted.dropFirst(2)
    }

    var body: some View {
        HStack(alignment: .bottom, spacing: 12) {
            ForEach(Array(columns.enumerated()), id: \.offset) { _, winner in
                VStack(spacing: 4) {
                    Image(systemName: "trophy").font(winner.place == 1 ? .largeTitle : .title2).foregroundStyle(Self.colour(winner.place))
                    Text(winner.name).font(.subheadline.weight(.bold)).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center)
                    Text("\(winner.points) points").font(.footnote).opacity(0.88)
                    if !winner.isPrize { Text("Just playing").font(.caption.weight(.semibold)).opacity(0.88) }
                    Text(quizOrdinal(winner.place)).font(.headline).foregroundStyle(Color(red: 0.14, green: 0.16, blue: 0.19))
                        .frame(maxWidth: 140)
                        .frame(height: winner.place == 1 ? 90 : winner.place == 2 ? 64 : 46)
                        .background(Self.colour(winner.place), in: UnevenRoundedRectangle(topLeadingRadius: 14, topTrailingRadius: 14))
                        .padding(.top, 4)
                }
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(quizOrdinal(winner.place))\(winner.isPrize ? " place" : ", just playing"): \(winner.name), \(winner.points) points")
                .accessibilitySortPriority(Double(10 - winner.place))
            }
        }
        .accessibilityElement(children: .contain)
    }
}

// MARK: - Review

struct QuizReviewView: View {
    var results: QuizResults
    @Binding var path: [QuizStep]
    var title = "All answers"
    /// Above the questions. The demo has its score there.
    var head: AnyView?
    private var language: SalahLanguage { QuizStore.shared.language(results.languages) }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 14) {
                if let head { head }
                ForEach(results.review) { question($0) }
            }
                .padding(.horizontal, 16).padding(.vertical, 8)
        }
        .environment(\.quizLanguage, language)
        .readableWidth(QuizLook.width)
        .dauraScreen(readable: false)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func question(_ item: QuizResults.Review) -> some View {
        let isUrdu = item.text.shown(language).isUrdu, isRight = item.yourChoice == item.correct
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Question \(item.index + 1)").font(.footnote.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                Spacer()
                if results.me != nil {
                    Label(isRight ? "Right" : item.yourChoice == nil ? "Missed" : "Wrong", systemImage: isRight ? "checkmark" : item.yourChoice == nil ? "minus" : "xmark")
                        .font(.footnote.weight(.semibold)).foregroundStyle(isRight ? Palette.green : item.yourChoice == nil ? Palette.muted : QuizLook.red)
                }
            }
            VStack(alignment: .leading, spacing: 10) {
                QuizWords(item.text).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
                ForEach(QuizShuffle.order(item.options, device: QuizStore.shared.device, round: results.roundId, index: item.index)) { option($0, item) }
            }
            .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
            if let lesson = QuizLesson(chapter: item.chapter, lesson: item.lesson) {
                Divider()
                Button { path.append(lesson.step) } label: {
                    HStack {
                        Label(lesson.name(language), systemImage: "book").font(.subheadline.weight(.semibold)).multilineTextAlignment(.leading)
                        Spacer(minLength: 8)
                        Chevron()
                    }
                    .frame(minHeight: 40)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain).foregroundStyle(Palette.green)
                .accessibilityHint("Opens the lesson")
            }
        }
        .card()
    }

    private func option(_ option: QuizOption, _ item: QuizResults.Review) -> some View {
        let isCorrect = option.id == item.correct, isMine = option.id == item.yourChoice
        return HStack(alignment: .firstTextBaseline, spacing: 10) {
            Image(systemName: isCorrect ? "checkmark.circle.fill" : isMine ? "xmark.circle" : "circle")
                .foregroundStyle(isCorrect ? Palette.green : isMine ? QuizLook.red : Palette.muted.opacity(0.5)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) {
                QuizWords(option.text, size: .small).fontWeight(isCorrect ? .semibold : .regular).foregroundStyle(Palette.ink)
                if isCorrect || isMine {
                    Text(isCorrect ? (isMine ? "Right, your answer" : "Right answer") : "Your answer").font(.caption.weight(.semibold))
                        .foregroundStyle(isCorrect ? Palette.green : QuizLook.red)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Share report card

/// Makes the report on this device, and opens the share sheet with it.
private struct QuizShareButton: View {
    var results: QuizResults
    @State private var file: URL?
    @State private var isBusy = false
    @State private var error: String?

    var body: some View {
        VStack(spacing: 8) {
            Button { Task { await share() } } label: {
                Label(isBusy ? "Preparing…" : "Share report card", systemImage: "square.and.arrow.up").font(.headline).foregroundStyle(Palette.green)
                    .frame(maxWidth: .infinity, minHeight: 50).background(Palette.green.opacity(0.12), in: Capsule()).contentShape(Capsule())
            }
            .buttonStyle(.plain).disabled(isBusy)
            QuizErrorText(text: error)
        }
        .sheet(isPresented: Binding { file != nil } set: { if !$0 { file = nil } }) {
            if let file { ShareSheet(items: [file]).ignoresSafeArea() }
        }
    }

    private func share() async {
        (isBusy, error) = (true, nil)
        defer { isBusy = false }
        // Drawing holds the screen for a moment, so what is shown meanwhile comes first.
        try? await Task.sleep(for: .milliseconds(60))
        do { file = try QuizReport(results: results, language: QuizStore.shared.language(results.languages), device: QuizStore.shared.device).file() } catch {
            self.error = "The PDF could not be made. Try again."
        }
    }
}

/// The player's own report on A4 pages, the same as on Android: the name on top, how it went, and every question.
/// The questions and answers are in the player's quiz language, the rest in English. It holds no email address and no other player's name.
@MainActor
struct QuizReport {
    var results: QuizResults
    var language: SalahLanguage
    /// The options stand in the order this device showed them.
    var device: String

    var name: String? { results.me.flatMap { $0.name.trimmingCharacters(in: .whitespacesAndNewlines) }.flatMap { $0.isEmpty ? nil : $0 } }

    /// Daura Live Quiz 2026-12-29 Bilal
    var fileName: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        return [results.title, formatter.string(from: QuizDate.date(results.startsAt)), name].compactMap { $0 }.joined(separator: " ")
            .components(separatedBy: CharacterSet(charactersIn: "/:\\").union(.newlines)).joined(separator: "-")
    }

    func file() throws -> URL {
        try ReportExporter.file(named: fileName, as: .pdf, blocks: [AnyView(set(header))] + results.review.map { AnyView(set(question($0))) }) { page, pages in
            AnyView(set(HStack {
                Text("Made in the Daura app")
                Spacer()
                Text("Page \(page) of \(pages)")
            }
            .font(.system(size: 9)).foregroundStyle(.secondary)))
        }
    }

    private func set(_ view: some View) -> some View { view.environment(\.layoutDirection, .leftToRight).environment(\.dynamicTypeSize, .large) }

    private var header: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline, spacing: 16) {
                VStack(alignment: .leading, spacing: 2) {
                    // As typed, in whatever letters.
                    if let name { Text(verbatim: name).font(.system(size: 24, weight: .bold)) }
                    Text(verbatim: results.title).font(.system(size: 14, weight: .semibold))
                    Text("\(QuizDate.day(results.startsAt)) \(String(Calendar(identifier: .gregorian).component(.year, from: QuizDate.date(results.startsAt)))), \(QuizDate.clock(results.startsAt))")
                        .font(.system(size: 11)).foregroundStyle(.secondary)
                }
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Text(verbatim: "Daura").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.green)
            }
            if let late = results.lateness { Text(verbatim: late).font(.system(size: 11)).foregroundStyle(.secondary) }
            if let me = results.me {
                HStack(alignment: .top, spacing: 6) {
                    if let place = results.place { fact(quizOrdinal(place), "place") }
                    fact("\(me.points)", "points")
                    fact("\(me.right) of \(me.total)", "right")
                    if !results.review.isEmpty {
                        fact("\(results.wrong)", "wrong")
                        fact("\(results.missed)", "missed")
                    }
                    if let time = me.averageMs { fact(String(format: "%.1f s", time / 1000), "average time") }
                }
                .padding(.vertical, 12).padding(.horizontal, 8)
                .background(Palette.green.opacity(0.07), in: RoundedRectangle(cornerRadius: 12))
            }
        }
        .padding(.bottom, 10)
    }

    private func fact(_ value: String, _ name: String) -> some View {
        VStack(spacing: 2) {
            Text(value).font(.system(size: 16, weight: .bold).monospacedDigit())
            Text(name).font(.system(size: 10)).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
    }

    /// Never cut in two: the pages are filled with whole ones.
    private func question(_ item: QuizResults.Review) -> some View {
        let isRight = item.yourChoice == item.correct, direction = item.text.shown(language).isUrdu ? LayoutDirection.rightToLeft : .leftToRight
        return VStack(alignment: .leading, spacing: 3) {
            HStack {
                Text("Question \(item.index + 1)").foregroundStyle(.secondary)
                Spacer()
                if results.me != nil {
                    Text(isRight ? "Right" : item.yourChoice == nil ? "Missed" : "Wrong").foregroundStyle(isRight ? Palette.green : item.yourChoice == nil ? Palette.goldDeep : QuizLook.red)
                }
            }
            .font(.system(size: 10, weight: .semibold))
            VStack(alignment: .leading, spacing: 1) {
                write(item.text, 13, .semibold).padding(.bottom, 2)
                ForEach(QuizShuffle.order(item.options, device: device, round: results.roundId, index: item.index)) { option($0, item) }
                if let lesson = QuizLesson(chapter: item.chapter, lesson: item.lesson) {
                    Text(lesson.name(.english)).font(.system(size: 9.5)).foregroundStyle(.secondary).padding(.top, 3)
                }
            }
            .environment(\.layoutDirection, direction)
        }
        .padding(.horizontal, 12).padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10).strokeBorder(Color(white: 0.85), lineWidth: 1))
        .padding(.bottom, 6)
    }

    private func option(_ option: QuizOption, _ item: QuizResults.Review) -> some View {
        let isCorrect = option.id == item.correct, isMine = option.id == item.yourChoice
        return HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: isCorrect ? "checkmark" : "xmark").font(.system(size: 10, weight: .bold)).foregroundStyle(isCorrect ? Palette.green : QuizLook.red)
                .opacity(isCorrect || isMine ? 1 : 0).frame(width: 12)
            write(option.text, 11.5, isCorrect ? .semibold : .regular)
            if isCorrect || isMine {
                Text(isCorrect ? isMine ? "Your answer, right" : "Right answer" : "Your answer").font(.system(size: 9.5, weight: .semibold))
                    .foregroundStyle(isCorrect ? Palette.green : QuizLook.red).fixedSize()
            }
        }
        .padding(.horizontal, 6).padding(.vertical, 1.5)
        .background(isCorrect ? Palette.green.opacity(0.09) : .clear, in: RoundedRectangle(cornerRadius: 5))
    }

    private func write(_ text: QuizText, _ size: CGFloat, _ weight: Font.Weight) -> some View {
        let shown = text.shown(language)
        return Group {
            // Nastaliq looks smaller than Latin letters of the same size.
            if shown.isUrdu { UrduText(shown.text, size: .fixed(size + 2)) } else { Text(verbatim: shown.text).font(.system(size: size, weight: weight)) }
        }
        .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
        .environment(\.layoutDirection, shown.isUrdu ? .rightToLeft : .leftToRight)
    }
}
