import SwiftUI

// The round itself: the waiting room, the questions, and the short pause after each. Nothing here says which answer was right:
// the server tells that only with the results. The screen stays on, and every time shown is the server's.

/// A question's or rule's words in the language of the screen, from the side it is read from.
struct QuizWords: View {
    enum Size { case small, text, title }
    var text: QuizText
    var size: Size
    @Environment(\.quizLanguage) private var language

    init(_ text: QuizText, size: Size = .text) { (self.text, self.size) = (text, size) }

    var body: some View {
        let (words, isUrdu) = text.shown(language)
        Group {
            if isUrdu {
                UrduText(words, size: size == .title ? .title : size == .text ? .text : .small)
            } else {
                Text(words).font(size == .title ? .title2.weight(.bold) : size == .text ? .body.weight(.medium) : .subheadline)
            }
        }
        .multilineTextAlignment(.leading)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
        .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
        .accessibilityLabel(words)
    }
}

extension Int {
    /// ۷ in Urdu.
    func quizDigits(_ isUrdu: Bool) -> String {
        isUrdu ? String(String(self).map { Character(UnicodeScalar(0x06F0 + UInt32($0.wholeNumberValue ?? 0))!) }) : String(self)
    }
}

struct QuizLiveView: View {
    @State private var store = QuizStore.shared
    @State private var asksToLeave = false

    var body: some View {
        let play = store.live.play
        Group {
            switch play.phase {
            case .joining, .waiting: QuizWaitingView(play: play)
            case .question, .closed:
                if let question = play.question { QuizQuestionView(question: question, play: play) { asksToLeave = true } }
            case .cancelled:
                QuizMessageView(symbol: "calendar.badge.exclamationmark", title: "This quiz was cancelled", text: "No points are counted. The next quiz will show in Learn Salah.")
            case .refused(let code, let message): refused(code, message)
            case .finished: LoadingState(text: "Working out the results…").dauraScreen()
            }
        }
        .overlay(alignment: .top) {
            if store.live.isLost { QuizLostBar(isComingBack: play.welcome != nil) }
        }
        .environment(\.quizLanguage, store.language(play.welcome?.languages ?? store.next?.round?.languages))
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
        .alert("Leave the quiz?", isPresented: $asksToLeave) {
            Button("Leave", role: .destructive) { store.close() }
            Button("Stay", role: .cancel) {}
        } message: {
            Text("The quiz goes on without you, and missed questions give no points. You can return from Learn Salah until it ends.")
        }
    }

    @ViewBuilder private func refused(_ code: String, _ message: String) -> some View {
        switch code {
        case "bad_name":
            // Back to the page where it is typed, with the reason.
            QuizNameAgainView(reason: message)
        case "full": QuizMessageView(symbol: "person.3.fill", title: "The quiz is full", text: "All places in this quiz are taken. You can register for the next one from Learn Salah.")
        case "closed": QuizMessageView(symbol: "clock", title: "The quiz has started", text: "Nobody can join after the start. You can register for the next one from Learn Salah.")
        case "not_open": QuizMessageView(symbol: "clock", title: "Joining is not open yet", text: "Come back when joining opens. Learn Salah shows the time.")
        default: QuizMessageView(symbol: "exclamationmark.triangle", title: "You could not join", text: message.isEmpty ? "Close this and try again from Learn Salah." : message)
        }
    }
}

private struct QuizNameAgainView: View {
    var reason: String
    @State private var store = QuizStore.shared
    @State private var name = QuizStore.shared.name
    /// It is known while the connection to the round is.
    @State private var round = QuizStore.shared.live.round

    var body: some View {
        QuizPage(title: "Join the quiz") {
            QuizNameCard(name: $name, note: "First name or nickname only.", error: reason)
        } foot: {
            QuizButton("Join now") { if let round { store.join(round, name: name.trimmingCharacters(in: .whitespacesAndNewlines)) } }.disabled(!QuizName.isPossible(name))
            Button("Close") { store.close() }.frame(minHeight: 44)
        }
    }
}

private struct QuizLostBar: View {
    var isComingBack: Bool
    var body: some View {
        HStack(spacing: 10) {
            ProgressView()
            Text(isComingBack ? "Connection lost. Coming back…" : "Connecting…").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink)
        }
        .padding(.horizontal, 16).padding(.vertical, 10)
        .background(Palette.card, in: Capsule())
        .shadow(color: .black.opacity(0.15), radius: 8, y: 2)
        .padding(.top, 4)
        .accessibilityElement(children: .combine)
        .onAppear { if isComingBack { AccessibilityNotification.Announcement("Connection lost. Coming back.").post() } }
    }
}

// MARK: - Waiting room

private struct QuizWaitingView: View {
    var play: QuizPlay
    @State private var store = QuizStore.shared
    @ScaledMetric(relativeTo: .largeTitle) private var digits: CGFloat = 60

    private var round: QuizNext.Round? { store.next?.round }

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                Text("\(store.title) starts in").font(.title3.weight(.bold)).multilineTextAlignment(.center).padding(.top, 28)
                countdown
                VStack(spacing: 4) {
                    if let welcome = play.welcome {
                        Text("You’re in, \(welcome.me.name)").font(.title3.weight(.bold))
                        if play.joined > 0 { Text(players(play.joined)).font(.subheadline).opacity(0.85) }
                        if welcome.me.registered { Text(welcome.me.enrolled ? "You’re in the prize round" : "You were not chosen for the prize this time. You play every question.").font(.subheadline).opacity(0.85) }
                    } else {
                        Text("Joining…").font(.title3.weight(.bold))
                    }
                }
                .multilineTextAlignment(.center)
                .accessibilityElement(children: .combine)
                VStack(alignment: .leading, spacing: 14) {
                    let total = play.welcome?.total ?? round?.questions ?? 0
                    if let round { rule("clock", "\(Int(round.answerSeconds)) seconds for each of the \(total) questions") }
                    rule("checkmark", "Your first tap is final")
                    if let round { rule("trophy", "\(round.points) points for each right answer. Speed only separates equal scores.") }
                    rule("list.clipboard", "The right answers and your points come at the end")
                }
                .padding(18)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(.white.opacity(0.10), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                QuizLanguageChoice(languages: play.welcome?.languages ?? round?.languages, isOnGreen: true).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 4)
            }
            .padding(.horizontal, 16)
            .frame(maxWidth: 520)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaInset(edge: .bottom) {
            Button { store.close() } label: {
                Text("Leave").font(.headline).frame(maxWidth: 488, minHeight: 52).overlay { Capsule().strokeBorder(.white.opacity(0.5)) }.contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 16).padding(.vertical, 10)
            .frame(maxWidth: .infinity)
            .background(Palette.greenDeep)
        }
        .foregroundStyle(.white)
        .background(Palette.greenDeep.ignoresSafeArea())
    }

    private var countdown: some View {
        QuizTicking(every: 0.25) { now in
            let start = play.welcome?.startsAt ?? round?.startsAt ?? now
            let left = QuizClock.seconds(until: start, now: now)
            let lead = round.map { $0.startsAt - $0.joinOpensAt } ?? 60_000
            ZStack {
                Circle().stroke(.white.opacity(0.18), lineWidth: 10)
                Circle().trim(from: 0, to: QuizClock.share(from: start - lead, to: start, now: now))
                    .stroke(Palette.goldOnGreen, style: StrokeStyle(lineWidth: 10, lineCap: .round)).rotationEffect(.degrees(-90))
                Text(left > 0 ? QuizClock.text(left) : "Now").font(.system(size: digits, weight: .bold).monospacedDigit()).minimumScaleFactor(0.4).lineLimit(1).padding(24)
            }
            .frame(width: 210, height: 210)
            .background { GeometricPattern().stroke(.white.opacity(0.10), lineWidth: 2).frame(width: 340, height: 340) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Starts in \(QuizClock.spoken(left))")
        }
        .padding(.vertical, 12)
        .task { await speak() }
    }

    /// Only near the end; the rest is read when VoiceOver is on the countdown.
    private func speak() async {
        for mark in [30, 10] {
            guard let start = play.welcome?.startsAt ?? round?.startsAt else { return }
            let wait = start - Int64(mark) * 1000 - store.now
            guard wait > 0 else { continue }
            try? await Task.sleep(for: .milliseconds(wait))
            if Task.isCancelled { return }
            AccessibilityNotification.Announcement("Starts in \(mark) seconds").post()
        }
    }

    private func rule(_ symbol: String, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Image(systemName: symbol).foregroundStyle(Palette.goldOnGreen).frame(width: 24).accessibilityHidden(true)
            Text(text).font(.subheadline).fixedSize(horizontal: false, vertical: true)
        }
    }
}

// MARK: - A question

private struct QuizQuestionView: View {
    var question: QuizQuestion
    var play: QuizPlay
    var leave: () -> Void
    @State private var store = QuizStore.shared
    @Environment(\.quizLanguage) private var language
    @Environment(\.dynamicTypeSize) private var textSize
    @AccessibilityFocusState private var isOnQuestion: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var isUrdu: Bool { question.text.shown(language).isUrdu }
    private var options: [QuizOption] { QuizShuffle.order(question.options, device: store.device, round: store.live.round ?? "", index: question.index) }

    var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: 14) {
                heading
                QuizTimer(question: question, isOver: play.closed != nil, isUrdu: isUrdu, reduceMotion: reduceMotion)
            }
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge) // the question and its options need the room more
            .padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 10)
            .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
            .readableBar(QuizLook.width)
            ScrollView {
                VStack(spacing: 12) {
                    QuizWords(question.text, size: textSize.isAccessibilitySize ? .text : .title).foregroundStyle(Palette.ink).padding(.vertical, 8)
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityFocused($isOnQuestion)
                    ForEach(Array(options.enumerated()), id: \.element.id) { place, option in
                        QuizOptionRow(option: option, mark: mark(place), isUrdu: isUrdu, state: state(option)) { store.live.tap(option.id) }
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 12)
                .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
            }
            .scrollBounceBehavior(.basedOnSize)
            .readableWidth(QuizLook.width)
            .id(question.index) // a new question starts at its top
            VStack(spacing: 2) {
                QuizStatus(question: question, play: play)
                Button("Leave", action: leave).font(.footnote.weight(.semibold)).frame(minWidth: 88, minHeight: 44)
            }
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .padding(.horizontal, 16)
            .readableBar(QuizLook.width)
        }
        .background(Palette.canvas.ignoresSafeArea())
        .sensoryFeedback(.selection, trigger: play.choice) { _, new in new != nil }
        .task(id: question.index) {
            isOnQuestion = true
            await speakTime()
        }
        .onChange(of: play.answer) { _, now in
            if now == .sent, play.closed == nil { say("Answer sent") } else if now == .late { say("Too late. This answer does not count.") }
        }
        .onChange(of: play.closed) { _, now in if now != nil, play.choice == nil { say("Time is up. No answer.") } }
    }

    private var heading: some View {
        let number = (question.index + 1).quizDigits(isUrdu), total = question.total.quizDigits(isUrdu)
        return count(number, total).frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private func count(_ number: String, _ total: String) -> some View {
        Group { if isUrdu { UrduText("سوال \(number) از \(total)", size: .small) } else { Text("Question \(number) of \(total)").font(.subheadline.weight(.semibold)) } }
            .foregroundStyle(Palette.ink).fixedSize().accessibilityLabel("Question \(question.index + 1) of \(question.total)")
    }

    private func mark(_ place: Int) -> String { isUrdu ? (place + 1).quizDigits(true) : String(UnicodeScalar(UInt8(65 + place % 26))) }

    private func state(_ option: QuizOption) -> QuizOptionRow.State {
        let isMine = play.choice == option.id
        guard isMine else { return play.choice == nil && play.closed == nil ? .open : .idle }
        return play.answer == .sent ? .sent : play.answer == .late ? .late : .sending
    }

    /// Twice in a question, and only if nothing was chosen: not every second.
    private func speakTime() async {
        for mark in [10, 5] {
            let wait = question.closesAt - Int64(mark) * 1000 - store.now
            guard wait > 1500 else { continue }
            try? await Task.sleep(for: .milliseconds(wait))
            if Task.isCancelled || store.live.play.choice != nil { return }
            say("\(mark) seconds left")
        }
    }

    private func say(_ text: String) { AccessibilityNotification.Announcement(text).post() }
}

private struct QuizTimer: View {
    var question: QuizQuestion
    var isOver: Bool
    var isUrdu: Bool
    var reduceMotion: Bool

    var body: some View {
        QuizTicking(every: reduceMotion ? 0.5 : 0.05) { now in
            let left = isOver ? 0 : QuizClock.seconds(until: question.closesAt, now: now)
            let whole = max(1, Double(question.closesAt - question.opensAt) / 1000)
            let share = isOver ? 0 : reduceMotion ? min(1, Double(left) / whole) : QuizClock.share(from: question.opensAt, to: question.closesAt, now: now)
            HStack(spacing: 14) {
                Capsule().fill(Palette.line).frame(height: 10)
                    .overlay(alignment: .leading) {
                        GeometryReader { Capsule().fill(left <= 5 ? QuizLook.red : Palette.gold).frame(width: share > 0 ? max(10, $0.size.width * share) : 0) }
                    }
                Text(left.quizDigits(isUrdu)).font(.title3.weight(.bold).monospacedDigit()).foregroundStyle(Palette.ink).frame(minWidth: 34, alignment: .trailing)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Time left")
            .accessibilityValue(QuizClock.spoken(left))
        }
    }
}

private struct QuizOptionRow: View {
    enum State { case open, idle, sending, sent, late }
    var option: QuizOption
    var mark: String
    var isUrdu: Bool
    var state: State
    var tap: () -> Void

    @Environment(\.quizLanguage) private var language
    private var isMine: Bool { [.sending, .sent, .late].contains(state) }

    var body: some View {
        Button(action: tap) {
            HStack(spacing: 14) {
                Text(mark).font(.subheadline.weight(.bold)).foregroundStyle(isMine ? .white : Palette.goldDeep).fixedSize().dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                    .frame(minWidth: 34, minHeight: 34).background(isMine ? QuizLook.green : Palette.gold.opacity(0.14), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    QuizWords(option.text).foregroundStyle(Palette.ink)
                    if let note { Text(note).font(.caption.weight(.semibold)).foregroundStyle(state == .late ? QuizLook.red : Palette.green) }
                }
                sign.accessibilityHidden(true)
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity, minHeight: 72) // room for "Your answer", so that nothing moves
            .background(isMine ? Palette.green.opacity(0.12) : .clear, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(border, lineWidth: isMine ? 2.5 : 1.5) }
            .contentShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
        .allowsHitTesting(state == .open)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(mark). \(option.text[language])")
        .accessibilityValue(spoken)
        .accessibilityAddTraits(isMine ? [.isButton, .isSelected] : .isButton)
        .accessibilityAction { if state == .open { tap() } }
    }

    private var border: Color {
        switch state {
        case .sending, .sent: Palette.green
        case .late: QuizLook.red
        default: Palette.line
        }
    }

    /// Words beside the colour and the sign.
    private var note: String? {
        switch state {
        case .sending, .sent: "Your answer"
        case .late: "Too late"
        default: nil
        }
    }

    private var spoken: String {
        switch state {
        case .sending: "Your answer, being sent"
        case .sent: "Your answer, sent"
        case .late: "Too late"
        default: ""
        }
    }

    @ViewBuilder private var sign: some View {
        switch state {
        case .sending: ProgressView()
        case .sent: Image(systemName: "paperplane.fill").foregroundStyle(Palette.green)
        case .late: Image(systemName: "clock.badge.xmark").foregroundStyle(QuizLook.red)
        default: EmptyView()
        }
    }
}

/// The line under the options.
private struct QuizStatus: View {
    var question: QuizQuestion
    var play: QuizPlay

    var body: some View {
        QuizTicking(every: 0.25) { now in
            Group {
                if let closed = play.closed {
                    let left = QuizClock.seconds(until: closed.until, now: now)
                    Text("\(play.answer == .sent ? "Your answer is in." : play.answer == .late ? "Too late. This answer does not count." : "No answer.") \(question.index + 1 == question.total ? "Results" : "Next question") in \(left) second\(left == 1 ? "" : "s")")
                } else {
                    switch play.answer {
                    case .none: Text(now >= question.closesAt ? "Time is up" : "Tap once. You cannot change it after.")
                    case .sending: Text("Sending your answer…")
                    case .sent: Label("Answer sent", systemImage: "checkmark.circle.fill").foregroundStyle(Palette.green)
                    case .late: Label("Too late. This answer does not count.", systemImage: "clock.badge.xmark").foregroundStyle(QuizLook.red)
                    }
                }
            }
            .font(.footnote.weight(.medium)).foregroundStyle(Palette.muted).monospacedDigit().multilineTextAlignment(.center)
        }
    }
}
