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
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared
    @State private var results: QuizResults?
    @State private var error: String?
    @State private var attempt = 0
    @State private var asksReport = false
    @State private var news: String?
    /// Why a report did not go out.
    @State private var failed: String?
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        Group {
            if let results { page(results) } else if let error {
                ContentUnavailableView { Label("The results could not be loaded", systemImage: "wifi.slash") } description: { Text(error) } actions: {
                    Button("Try Again") { self.error = nil; attempt += 1 }.primaryActionStyle().tint(QuizLook.green)
                }
                .dauraScreen()
            } else { LoadingState(text: "Working out the results…").dauraScreen() }
        }
        .navigationTitle("Results")
        .task(id: attempt) { await load() }
    }

    private func load() async {
        guard results == nil else { return }
        // Every phone asks when the last answer has been shown, and the server may still be counting.
        for _ in 0..<30 {
            do {
                results = try await store.results(round)
                store.saw(results: round)
                await store.refresh() // the next round, to register for
                return
            } catch let failure as QuizError where failure.code == "not_ready" {
                try? await Task.sleep(for: .seconds(Double.random(in: 1...1.6)))
            } catch let failure as QuizError where failure.code == "unauthorized" {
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
                    Text("Winners").font(.title3.weight(.bold)).accessibilityAddTraits(.isHeader)
                    if results.winners.isEmpty {
                        Text(results.nobody).multilineTextAlignment(.center).font(.subheadline).opacity(0.88).padding(.bottom, 8)
                    } else if results.winners.count <= 3, !textSize.isAccessibilitySize {
                        QuizPodium(winners: results.winners).padding(.bottom, -20) // it stands on the card's edge
                    } else {
                        list(results.winners)
                    }
                }
                .frame(maxWidth: .infinity)
            }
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
            QuizRulesLink()
        } foot: {
            if !results.review.isEmpty { QuizButton("See all answers") { path.append(.review(results)) } }
            if let next = upcoming { QuizSoftButton("Enroll for \(QuizDate.day(next.startsAt))") { path.append(.choose(next)) } }
        }
    }

    /// The next round, if it can still be registered for and is not yet.
    private var upcoming: QuizTarget? {
        guard let next = store.next, next.on, let target = next.target else { return nil }
        if target.id != round { return next.me?.registered == true || store.now >= target.registerClosesAt ? nil : target }
        return next.me?.followingRegistered == true ? nil : next.followingTarget
    }

    private func list(_ winners: [QuizResults.Winner]) -> some View {
        VStack(spacing: 10) {
            ForEach(Array(winners.sorted { $0.place < $1.place }.enumerated()), id: \.offset) { _, winner in
                HStack(spacing: 12) {
                    Image(systemName: "trophy.fill").foregroundStyle(QuizPodium.colour(winner.place)).accessibilityHidden(true)
                    VStack(alignment: .leading) {
                        Text("\(quizOrdinal(winner.place)): \(winner.name)").font(.headline)
                        Text("\(winner.points) points").font(.subheadline).opacity(0.88)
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
            }
            Divider()
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12)) : AnyLayout(HStackLayout(alignment: .top))
            layout {
                fact("\(me.right)", "right")
                fact("\(results.wrong)", "wrong")
                fact("\(results.missed)", "missed")
                if let time = me.averageMs { fact(String(format: "%.1f s", time / 1000), "average time", spoken: String(format: "%.1f seconds average time", time / 1000)) }
            }
        }
        .card()
    }

    private func fact(_ value: String, _ name: String, spoken: String? = nil) -> some View {
        VStack(spacing: 2) {
            Text(value).font(.title3.weight(.bold).monospacedDigit()).foregroundStyle(Palette.ink)
            Text(name).font(.footnote).foregroundStyle(Palette.muted)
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

private struct QuizPodium: View {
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
                    Text(quizOrdinal(winner.place)).font(.headline).foregroundStyle(Color(red: 0.14, green: 0.16, blue: 0.19))
                        .frame(maxWidth: 140)
                        .frame(height: winner.place == 1 ? 90 : winner.place == 2 ? 64 : 46)
                        .background(Self.colour(winner.place), in: UnevenRoundedRectangle(topLeadingRadius: 14, topTrailingRadius: 14))
                        .padding(.top, 4)
                }
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(quizOrdinal(winner.place)) place: \(winner.name), \(winner.points) points")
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
    private var language: SalahLanguage { QuizStore.shared.language(results.languages) }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 14) { ForEach(results.review) { question($0) } }
                .padding(.horizontal, 16).padding(.vertical, 8)
        }
        .environment(\.quizLanguage, language)
        .readableWidth(QuizLook.width)
        .dauraScreen(readable: false)
        .navigationTitle("All answers")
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
