import SwiftUI

// The round itself: the waiting room, a question, and its answer. The screen stays on, and every time shown is the server's.

/// A question's or rule's words in the language chosen in Learn Salah.
struct QuizWords: View {
    enum Size { case small, text, title }
    var text: QuizText
    var size: Size
    @AppStorage(SalahLanguage.storageKey) private var language = SalahLanguage.english

    init(_ text: QuizText, size: Size = .text) { (self.text, self.size) = (text, size) }

    var body: some View {
        let isUrdu = text.isUrdu(language)
        Group {
            if isUrdu {
                UrduText(text.ur, size: size == .title ? .title : size == .text ? .text : .small)
            } else {
                Text(text[language]).font(size == .title ? .title2.weight(.bold) : size == .text ? .body.weight(.medium) : .subheadline)
            }
        }
        .multilineTextAlignment(.leading)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
        .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
        .accessibilityLabel(text[language])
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
            case .question, .reveal:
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
                }
                .padding(18)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(.white.opacity(0.10), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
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
                GeometricPattern().stroke(.white.opacity(0.10), lineWidth: 2).frame(width: 340, height: 340)
                Circle().stroke(.white.opacity(0.18), lineWidth: 10)
                Circle().trim(from: 0, to: QuizClock.share(from: start - lead, to: start, now: now))
                    .stroke(Palette.goldOnGreen, style: StrokeStyle(lineWidth: 10, lineCap: .round)).rotationEffect(.degrees(-90))
                Text(left > 0 ? QuizClock.text(left) : "Now").font(.system(size: digits, weight: .bold).monospacedDigit()).minimumScaleFactor(0.4).lineLimit(1).padding(24)
            }
            .frame(width: 210, height: 210)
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

// MARK: - A question and its answer

private struct QuizQuestionView: View {
    var question: QuizQuestion
    var play: QuizPlay
    var leave: () -> Void
    @State private var store = QuizStore.shared
    @AppStorage(SalahLanguage.storageKey) private var language = SalahLanguage.english
    @AccessibilityFocusState private var isOnQuestion: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var isUrdu: Bool { question.text.isUrdu(language) }
    private var options: [QuizOption] { QuizShuffle.order(question.options, device: store.device, round: store.live.round ?? "", index: question.index) }

    var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: 14) {
                heading
                QuizTimer(question: question, isOver: play.reveal != nil, isUrdu: isUrdu, reduceMotion: reduceMotion)
            }
            .padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 10)
            .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
            .readableBar(QuizLook.width)
            ScrollView {
                VStack(spacing: 12) {
                    QuizWords(question.text, size: .title).foregroundStyle(Palette.ink).padding(.vertical, 8)
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityFocused($isOnQuestion)
                    ForEach(Array(options.enumerated()), id: \.element.id) { place, option in
                        QuizOptionRow(option: option, mark: mark(place), isUrdu: isUrdu, state: state(option)) { store.live.tap(option.id) }
                    }
                    if let reveal = play.reveal { QuizRevealCard(play: play, reveal: reveal) }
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
            .padding(.horizontal, 16)
            .readableBar(QuizLook.width)
        }
        .background(Palette.canvas.ignoresSafeArea())
        .sensoryFeedback(.selection, trigger: play.choice) { _, new in new != nil }
        .sensoryFeedback(trigger: play.phase) { _, new in new == .reveal && play.choice != nil ? (play.isRight ? .success : .error) : nil }
        .task(id: question.index) {
            isOnQuestion = true
            await speakTime()
        }
        .onChange(of: play.answer) { _, now in
            if now == .sent, play.reveal == nil { say("Answer sent") } else if now == .late, play.reveal == nil { say("Too late. This answer does not count.") }
        }
        .onChange(of: play.reveal) { _, now in if let now { say(spoken(now)) } }
    }

    private var heading: some View {
        let number = (question.index + 1).quizDigits(isUrdu), total = question.total.quizDigits(isUrdu), points = play.points.quizDigits(isUrdu)
        return ViewThatFits(in: .horizontal) {
            HStack { count(number, total); Spacer(); score(points) }
            VStack(alignment: .leading, spacing: 4) { count(number, total); score(points) }.frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    @ViewBuilder private func count(_ number: String, _ total: String) -> some View {
        Group { if isUrdu { UrduText("سوال \(number) از \(total)", size: .small) } else { Text("Question \(number) of \(total)").font(.subheadline.weight(.semibold)) } }
            .foregroundStyle(Palette.ink).fixedSize().accessibilityLabel("Question \(question.index + 1) of \(question.total)")
    }

    @ViewBuilder private func score(_ points: String) -> some View {
        Group { if isUrdu { UrduText("\(points) پوائنٹس", size: .small) } else { Text("\(points) points").font(.subheadline.weight(.semibold)) } }
            .foregroundStyle(Palette.goldDeep).fixedSize().accessibilityLabel("\(play.points) points")
    }

    private func mark(_ place: Int) -> String { isUrdu ? (place + 1).quizDigits(true) : String(UnicodeScalar(UInt8(65 + place % 26))) }

    private func state(_ option: QuizOption) -> QuizOptionRow.State {
        let isMine = play.choice == option.id
        if let reveal = play.reveal { return option.id == reveal.correct ? .right(isMine: isMine) : isMine ? .wrong : .idle }
        guard isMine else { return play.choice == nil ? .open : .idle }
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

    private func spoken(_ reveal: QuizReveal) -> String {
        let place = options.firstIndex { $0.id == reveal.correct }
        let answer = place.map { "\(mark($0)), \(options[$0].text[language])" } ?? ""
        return play.isRight ? "Right. \(play.gained) points." : "\(play.choice == nil ? "No answer." : play.answer == .late ? "Too late." : "Not right.") The right answer is \(answer)"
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
    enum State: Equatable { case open, idle, sending, sent, late, right(isMine: Bool), wrong }
    var option: QuizOption
    var mark: String
    var isUrdu: Bool
    var state: State
    var tap: () -> Void

    private var isRight: Bool { if case .right = state { true } else { false } }
    private var isMine: Bool { [.sending, .sent, .late, .wrong, .right(isMine: true)].contains(state) }

    var body: some View {
        Button(action: tap) {
            HStack(spacing: 14) {
                Text(mark).font(.subheadline.weight(.bold)).foregroundStyle(isRight ? .white : Palette.goldDeep)
                    .frame(minWidth: 34, minHeight: 34).background(isRight ? .white.opacity(0.2) : Palette.gold.opacity(0.14), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    QuizWords(option.text).foregroundStyle(isRight ? .white : Palette.ink)
                    if let note { Text(note).font(.caption.weight(.semibold)).foregroundStyle(isRight ? .white : state == .wrong || state == .late ? QuizLook.red : Palette.green) }
                }
                sign.accessibilityHidden(true)
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity, minHeight: 64)
            .background(isRight ? QuizLook.green : Palette.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(border, lineWidth: isMine && !isRight ? 2.5 : 1.5) }
            .contentShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
        .allowsHitTesting(state == .open)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(mark). \(option.text[QuizLanguage.current])")
        .accessibilityValue(spoken)
        .accessibilityAddTraits(isMine ? [.isButton, .isSelected] : .isButton)
        .accessibilityAction { if state == .open { tap() } }
    }

    private var border: Color {
        switch state {
        case .sending, .sent: Palette.green
        case .wrong, .late: QuizLook.red
        default: isRight ? .clear : Palette.line
        }
    }

    /// Words beside the colour and the sign.
    private var note: String? {
        switch state {
        case .sending, .sent, .wrong, .right(isMine: true): "Your answer"
        case .late: "Too late"
        case .right(isMine: false): "Right answer"
        default: nil
        }
    }

    private var spoken: String {
        switch state {
        case .right(let isMine): isMine ? "Right, your answer" : "Right answer"
        case .wrong: "Your answer, not right"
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
        case .right: Image(systemName: "checkmark").font(.title3.weight(.bold)).foregroundStyle(.white)
        case .wrong: Image(systemName: "xmark").font(.title3.weight(.bold)).foregroundStyle(QuizLook.red)
        case .late: Image(systemName: "clock.badge.xmark").foregroundStyle(QuizLook.red)
        default: EmptyView()
        }
    }
}

enum QuizLanguage {
    static var current: SalahLanguage { UserDefaults.standard.string(forKey: SalahLanguage.storageKey).flatMap(SalahLanguage.init) ?? .english }
}

private struct QuizRevealCard: View {
    var play: QuizPlay
    var reveal: QuizReveal
    @AppStorage(SalahLanguage.storageKey) private var language = SalahLanguage.english

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(title).font(.headline)
                Spacer()
                Text("+\(play.gained) points").font(.headline)
            }
            .foregroundStyle(play.isRight ? Palette.green : Palette.ink)
            if let name = QuizLesson(chapter: reveal.chapter, lesson: reveal.lesson)?.name(language) { Text(name).font(.subheadline).foregroundStyle(Palette.ink) }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(play.isRight ? Palette.green.opacity(0.12) : Palette.gold.opacity(0.12), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityElement(children: .combine)
    }

    private var title: String { play.isRight ? "Right" : play.choice == nil ? "No answer" : play.answer == .late ? "Too late" : "Not right" }
}

/// The line under the options.
private struct QuizStatus: View {
    var question: QuizQuestion
    var play: QuizPlay

    var body: some View {
        QuizTicking(every: 0.25) { now in
            Group {
                if let reveal = play.reveal {
                    let left = QuizClock.seconds(until: reveal.until, now: now)
                    Text("\(question.index + 1 == question.total ? "Results" : "Next question") in \(left) second\(left == 1 ? "" : "s")")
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
