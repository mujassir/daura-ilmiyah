import SwiftUI

// The demo's screens: what it is, a short countdown, the three questions on the round's own question page, and the answers.
// It covers the quiz and closes back to it. See QuizDemo.swift.

/// Runs a `QuizDemo` in time.
@MainActor @Observable
final class QuizDemoHost {
    private(set) var demo: QuizDemo?
    @ObservationIgnored private var work: Task<Void, Never>?

    func start() {
        stop()
        demo = QuizDemo(now: QuizClock.ticks())
        work = Task { [weak self] in
            while !Task.isCancelled, let time = self?.demo?.wakes {
                let wait = time - QuizClock.ticks()
                // In short steps, so that a phone that was away catches up at once.
                if wait > 0 { try? await Task.sleep(for: .milliseconds(min(wait, 250)), tolerance: .zero) } else { self?.demo?.pass(now: QuizClock.ticks()) }
            }
        }
    }

    func stop() {
        work?.cancel()
        (work, demo) = (nil, nil)
    }

    func tap(_ option: String) { demo?.tap(option, now: QuizClock.ticks()) }
}

/// On the pages before a round. Not there for children, who never see those pages.
struct QuizDemoButton: View {
    @State private var isShown = false

    var body: some View {
        QuizSoftButton("Try a demo") { isShown = true }
            .accessibilityHint("3 practice questions. Nothing is saved.")
            .fullScreenCover(isPresented: $isShown) { QuizDemoView().tint(Palette.green) }
    }
}

struct QuizDemoView: View {
    @State private var host = QuizDemoHost()
    @State private var results: QuizResults?
    @State private var store = QuizStore.shared
    @Environment(\.dismiss) private var dismiss

    private var isPlaying: Bool { host.demo != nil }

    var body: some View {
        NavigationStack {
            Group {
                if let results { result(results) } else if let demo = host.demo { playing(demo) } else { intro }
            }
            .toolbar {
                if !isPlaying {
                    ToolbarItem(placement: .cancellationAction) { Button { dismiss() } label: { Label("Close", systemImage: "xmark") } }
                }
            }
            .toolbarVisibility(isPlaying ? .hidden : .automatic, for: .navigationBar)
        }
        .environment(\.quizLanguage, store.language(nil))
        // The demo's times are the steady counter's, which no answer of the server can move.
        .environment(\.quizNow) { QuizClock.ticks() }
        .onChange(of: host.demo?.play.phase) { _, phase in
            guard phase == .finished, let demo = host.demo else { return }
            results = demo.results
            host.stop()
        }
        .onChange(of: isPlaying) { _, now in UIApplication.shared.isIdleTimerDisabled = now }
        .onDisappear {
            host.stop()
            UIApplication.shared.isIdleTimerDisabled = false
        }
    }

    private var intro: some View {
        QuizPage(title: "Demo") {
            HeroCard {
                VStack(spacing: 6) {
                    Text("Try the quiz").font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                    Text("\(QuizDemo.items.count) practice questions, \(QuizDemo.answer / 1000) seconds each. Nothing is saved.").font(.subheadline)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
            }
            VStack(alignment: .leading, spacing: 12) {
                QuizPoint(text: "It plays like the real quiz")
                QuizPoint(text: "You can change your answer until time is up")
                QuizPoint(text: "The right answers come at the end")
                QuizPoint(text: "These questions are never in the real quiz")
                QuizPoint(text: "No points and no places", isYes: false)
            }
            .card(padding: 18)
            QuizLanguageChoice(languages: nil).foregroundStyle(Palette.ink).card()
        } foot: {
            QuizButton("Start") { host.start() }
        }
    }

    @ViewBuilder private func playing(_ demo: QuizDemo) -> some View {
        switch demo.play.phase {
        case .question, .closed:
            if let question = demo.play.question {
                QuizQuestionView(question: question, play: demo.play, round: QuizDemo.round, isDemo: true, hasChosen: { host.demo?.play.choice != nil },
                                 tap: { host.tap($0) }, leave: { host.stop() })
            }
        default: QuizDemoCountdown(startsAt: demo.startsAt) { host.stop() }
        }
    }

    private func result(_ results: QuizResults) -> some View {
        let right = results.me?.right ?? 0
        return QuizReviewView(results: results, path: .constant([]), title: "Demo", head: AnyView(
            HeroCard {
                VStack(spacing: 6) {
                    Text("\(right) of \(results.questions) right").font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                    Text("This was a demo. Nothing was saved.").font(.subheadline)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
            }
        ))
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 10) {
                QuizButton("Done") { dismiss() }
                QuizSoftButton("Play again") {
                    self.results = nil
                    host.start()
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .readableBar(QuizLook.width)
            .background(Palette.canvas)
        }
        .onAppear { AccessibilityNotification.Announcement("\(right) of \(results.questions) right").post() }
    }
}

/// A few seconds to get ready, in the look of the waiting room.
private struct QuizDemoCountdown: View {
    var startsAt: Int64
    var leave: () -> Void
    @ScaledMetric(relativeTo: .largeTitle) private var digits: CGFloat = 72

    var body: some View {
        VStack(spacing: 24) {
            Spacer()
            Text("The demo starts in").font(.title3.weight(.bold))
            QuizTicking(every: 0.05) { now in
                let left = QuizClock.seconds(until: startsAt, now: now)
                ZStack {
                    Circle().stroke(.white.opacity(0.18), lineWidth: 10)
                    Circle().trim(from: 0, to: QuizClock.share(from: startsAt - QuizDemo.lead, to: startsAt, now: now))
                        .stroke(Palette.goldOnGreen, style: StrokeStyle(lineWidth: 10, lineCap: .round)).rotationEffect(.degrees(-90))
                    Text(left > 0 ? String(left) : "Now").font(.system(size: digits, weight: .bold).monospacedDigit()).minimumScaleFactor(0.4).lineLimit(1).padding(24)
                }
                .frame(width: 210, height: 210)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Starts in \(QuizClock.spoken(left))")
            }
            Text("\(QuizDemo.items.count) questions, \(QuizDemo.answer / 1000) seconds each").font(.subheadline).opacity(0.85)
            Spacer()
            Button(action: leave) {
                Text("Leave").font(.headline).frame(maxWidth: 488, minHeight: 52).overlay { Capsule().strokeBorder(.white.opacity(0.5)) }.contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .padding(.vertical, 10)
        }
        .multilineTextAlignment(.center)
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity)
        .foregroundStyle(.white)
        .background(Palette.greenDeep.ignoresSafeArea())
    }
}
