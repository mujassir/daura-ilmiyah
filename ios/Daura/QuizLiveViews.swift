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
                if let question = play.question {
                    QuizQuestionView(question: question, play: play, round: store.live.round ?? "", hasChosen: { store.live.play.choice != nil },
                                     tap: { store.live.tap($0) }, leave: { asksToLeave = true })
                }
            case .cancelled:
                QuizMessageView(symbol: "calendar.badge.exclamationmark", title: "This quiz is cancelled", text: "No points are counted. See Learn for the next date.")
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
            Text("The quiz goes on without you, and missed questions give no points. You can return from Learn until it ends.")
        }
    }

    @ViewBuilder private func refused(_ code: String, _ message: String) -> some View {
        switch code {
        case "bad_name":
            // Back to the page where it is typed, with the reason.
            QuizNameAgainView(reason: message)
        case "full": QuizMessageView(symbol: "person.3.fill", title: "The quiz is full", text: "All places in this quiz are taken. You can enroll for the next one from Learn.")
        case "closed": QuizMessageView(symbol: "clock", title: "Joining has closed", text: "The last question is on, or the quiz is over. You can enroll for the next one from Learn.")
        case "not_open": QuizMessageView(symbol: "clock", title: "Joining is not open yet", text: "Come back when joining opens. Learn shows the time.")
        default: QuizMessageView(symbol: "exclamationmark.triangle", title: "You could not join", text: message.isEmpty ? "Close this and try again from Learn." : message)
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
                Text(late == nil ? "\(store.title) starts in" : "Your first question opens in").font(.title3.weight(.bold)).multilineTextAlignment(.center).padding(.top, 28)
                countdown
                VStack(spacing: 4) {
                    if let welcome = play.welcome {
                        Text("You’re in, \(welcome.me.name)").font(.title3.weight(.bold))
                        if play.joined > 0 { Text(players(play.joined)).font(.subheadline).opacity(0.85) }
                        if welcome.me.registered { Text(welcome.me.enrolled ? "You’re in the prize round" : late == nil ? "You are not in the prize round this time. You play every question." : "You are not in the prize round this time").font(.subheadline).opacity(0.85) }
                    } else {
                        Text("Joining…").font(.title3.weight(.bold))
                    }
                }
                .multilineTextAlignment(.center)
                .accessibilityElement(children: .combine)
                VStack(alignment: .leading, spacing: 14) {
                    let total = (play.welcome?.total ?? round?.questions ?? 0) - (play.welcome?.first ?? 0)
                    if let late { rule("arrow.right.circle", late) }
                    if let round { rule("clock", total == 1 ? "\(Int(round.answerSeconds)) seconds for the question" : "\(Int(round.answerSeconds)) seconds for each of the \(total) questions") }
                    rule("checkmark", "You can change your answer until time is up")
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

    private var late: String? { play.welcome?.lateWords }

    private var countdown: some View {
        QuizTicking(every: 0.25) { now in
            let start = play.welcome?.opensAt ?? round?.startsAt ?? now
            let left = QuizClock.seconds(until: start, now: now)
            let lead = round.map { late == nil ? $0.startsAt - $0.joinOpensAt : $0.each } ?? 60_000
            ZStack {
                Circle().stroke(.white.opacity(0.18), lineWidth: 10)
                Circle().trim(from: 0, to: QuizClock.share(from: start - lead, to: start, now: now))
                    .stroke(Palette.goldOnGreen, style: StrokeStyle(lineWidth: 10, lineCap: .round)).rotationEffect(.degrees(-90))
                Text(left > 0 ? QuizClock.text(left) : "Now").font(.system(size: digits, weight: .bold).monospacedDigit()).minimumScaleFactor(0.4).lineLimit(1).padding(24)
            }
            .frame(width: 210, height: 210)
            .background { GeometricPattern().stroke(.white.opacity(0.10), lineWidth: 2).frame(width: 340, height: 340) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(late == nil ? "Starts" : "Opens") in \(QuizClock.spoken(left))")
        }
        .padding(.vertical, 12)
        .task { await speak() }
    }

    /// Only near the end; the rest is read when VoiceOver is on the countdown.
    private func speak() async {
        for mark in [30, 10] {
            guard let start = play.welcome?.opensAt ?? round?.startsAt else { return }
            let wait = start - Int64(mark) * 1000 - store.now
            guard wait > 0 else { continue }
            try? await Task.sleep(for: .milliseconds(wait))
            if Task.isCancelled { return }
            AccessibilityNotification.Announcement("\(late == nil ? "Starts" : "Opens") in \(mark) seconds").post()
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

/// The page of a round's question, and of the demo's.
struct QuizQuestionView: View {
    var question: QuizQuestion
    var play: QuizPlay
    /// For the order of the options.
    var round: String
    var isDemo = false
    /// As it is now, not as it was when this page was drawn.
    var hasChosen: () -> Bool
    var tap: (String) -> Void
    var leave: () -> Void
    @State private var store = QuizStore.shared
    @Environment(\.quizNow) private var now
    @Environment(\.quizLanguage) private var language
    @Environment(\.dynamicTypeSize) private var textSize
    @AccessibilityFocusState private var isOnQuestion: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var flash = 0.0

    private var isUrdu: Bool { question.text.shown(language).isUrdu }
    private var options: [QuizOption] { QuizShuffle.order(question.options, device: store.device, round: round, index: question.index) }

    var body: some View {
        VStack(spacing: 0) {
            QuizTimer(question: question, isOver: play.closed != nil, isUrdu: isUrdu, reduceMotion: reduceMotion, heading: heading)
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
                        QuizOptionRow(option: option, mark: mark(place), isUrdu: isUrdu, state: state(option), isOver: play.closed != nil) { tap(option.id) }
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 12)
                .environment(\.layoutDirection, isUrdu ? .rightToLeft : .leftToRight)
            }
            .scrollBounceBehavior(.basedOnSize)
            .readableWidth(QuizLook.width)
            .id(question.index) // a new question starts at its top
            VStack(spacing: 2) {
                // In the pause the lines give way to a card that says what happened and what comes.
                if let pause = play.pause, let words = play.pauseWords, let closed = play.closed {
                    QuizPauseCard(kind: pause, words: words, from: question.closesAt, until: closed.until)
                        // It comes up, and goes at once: the next question should not open under a card that is leaving.
                        .transition(.asymmetric(insertion: reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity), removal: .identity))
                } else {
                    QuizStatus(question: question, play: play)
                }
                Button("Leave", action: leave).font(.footnote.weight(.semibold)).frame(minWidth: 88, minHeight: 44)
            }
            .animation(.spring(duration: 0.35), value: play.pause)
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .padding(.horizontal, 16)
            .readableBar(QuizLook.width)
        }
        .background(Palette.canvas.ignoresSafeArea())
        // A miss is not to be overlooked: the edge of the screen lights up once, in gold.
        .overlay { Rectangle().strokeBorder(Palette.gold, lineWidth: 6).opacity(flash).ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true) }
        .sensoryFeedback(.selection, trigger: play.choice) { _, new in new != nil }
        .sensoryFeedback(.warning, trigger: play.pause) { _, new in new == .missed }
        .onChange(of: play.pause) { _, now in
            if let words = play.pauseWords { say("\(words.title). \(words.text)") }
            guard now == .missed, !reduceMotion else { return }
            flash = 1
            Task {
                try? await Task.sleep(for: .milliseconds(150))
                withAnimation(.easeOut(duration: 0.8)) { flash = 0 }
            }
        }
        .task(id: question.index) { isOnQuestion = true }
        .task(id: question.closesAt) { await speakTime() } // its times can still change
        .onChange(of: play.answer) { _, now in
            if now == .sent, play.closed == nil { say("Answer sent") } else if now == .late { say("Too late") }
        }
    }

    private var heading: some View {
        let words = "Question \(question.index + 1) of \(question.total)"
        return HStack(spacing: 6) {
            if isUrdu { UrduText("سوال", size: .small) }
            // The marks keep 1/4 from turning into 4/1 on the right-to-left page.
            Text(verbatim: isUrdu ? "\u{2066}\(question.index + 1)/\(question.total)\u{2069}" : words).font(.subheadline.weight(.semibold))
            // Nobody should take the demo for the round.
            if isDemo {
                Text("Demo").font(.caption.weight(.bold)).foregroundStyle(Palette.goldDeep)
                    .padding(.horizontal, 8).padding(.vertical, 3).background(Palette.gold.opacity(0.18), in: Capsule()).padding(.leading, 4)
            }
        }
        .foregroundStyle(Palette.ink).fixedSize()
        .accessibilityElement(children: .ignore).accessibilityLabel(isDemo ? "Demo. \(words)" : words)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func mark(_ place: Int) -> String { isUrdu ? (place + 1).quizDigits(true) : String(UnicodeScalar(UInt8(65 + place % 26))) }

    private func state(_ option: QuizOption) -> QuizOptionRow.State {
        let isMine = play.choice == option.id
        guard isMine else { return play.answer != .late && play.closed == nil ? .open : .idle }
        return play.answer == .sent ? .sent : play.answer == .late ? .late : .sending
    }

    /// Twice in a question, and only if nothing was chosen: not every second.
    private func speakTime() async {
        for mark in [10, 5] {
            let wait = question.closesAt - Int64(mark) * 1000 - now()
            guard wait > 1500 else { continue }
            try? await Task.sleep(for: .milliseconds(wait))
            if Task.isCancelled || hasChosen() { return }
            say("\(mark) seconds left")
        }
    }

    private func say(_ text: String) { AccessibilityNotification.Announcement(text).post() }
}

/// The heading, and below it the bar with the seconds at its end. In Urdu they stand in the centre of the heading's line, in ordinary digits.
private struct QuizTimer<Heading: View>: View {
    var question: QuizQuestion
    var isOver: Bool
    var isUrdu: Bool
    var reduceMotion: Bool
    var heading: Heading

    private func seconds(_ left: Int) -> some View {
        Text(verbatim: String(left)).font((isUrdu ? Font.title2 : .title3).weight(.bold).monospacedDigit()).foregroundStyle(Palette.ink)
    }

    var body: some View {
        QuizTicking(every: reduceMotion ? 0.5 : 0.05) { now in
            let whole = max(1, Double(question.closesAt - question.opensAt) / 1000)
            let left = isOver ? 0 : min(Int(whole), QuizClock.seconds(until: question.closesAt, now: now))
            let share = isOver ? 0 : reduceMotion ? min(1, Double(left) / whole) : QuizClock.share(from: question.opensAt, to: question.closesAt, now: now)
            VStack(spacing: isUrdu ? 10 : 14) {
                // Heard with the bar, in Urdu too.
                heading.overlay { if isUrdu { seconds(left).fixedSize().accessibilityHidden(true) } }
                HStack(spacing: 14) {
                    Capsule().fill(Palette.line).frame(height: 10)
                        .overlay(alignment: .leading) {
                            GeometryReader { Capsule().fill(left <= 5 ? QuizLook.red : Palette.gold).frame(width: share > 0 ? max(10, $0.size.width * share) : 0) }
                        }
                    if !isUrdu { seconds(left).frame(minWidth: 34, alignment: .trailing) }
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Time left")
                .accessibilityValue(QuizClock.spoken(left))
            }
        }
    }
}

private struct QuizOptionRow: View {
    enum State { case open, idle, sending, sent, late }
    var option: QuizOption
    var mark: String
    var isUrdu: Bool
    var state: State
    /// The question's time is over.
    var isOver = false
    var tap: () -> Void

    @Environment(\.quizLanguage) private var language
    private var isMine: Bool { [.sending, .sent, .late].contains(state) }

    var body: some View {
        Button(action: tap) {
            HStack(spacing: 14) {
                Text(mark).font(.subheadline.weight(.bold)).foregroundStyle(isMine ? Palette.canvas : Palette.goldDeep).fixedSize().dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                    .frame(minWidth: 34, minHeight: 34).background(isMine ? Palette.ink : Palette.gold.opacity(0.14), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    QuizWords(option.text).foregroundStyle(Palette.ink)
                    if let note { Text(note).font(.caption.weight(.semibold)).foregroundStyle(Palette.muted) }
                }
                sign.accessibilityHidden(true)
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity, minHeight: 72) // room for "Your answer", so that nothing moves
            .background(isMine ? Palette.ink.opacity(0.07) : .clear, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(border, lineWidth: isMine ? 2.5 : 1.5) }
            .contentShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
        .opacity(isOver && !isMine ? 0.45 : 1)
        .allowsHitTesting(state == .open)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(mark). \(option.text[language])")
        .accessibilityValue(spoken)
        .accessibilityAddTraits(isMine ? [.isButton, .isSelected] : .isButton)
        .accessibilityAction { if state == .open { tap() } }
    }

    /// Neither green nor red: that would look like right or wrong.
    private var border: Color { isMine ? Palette.ink : Palette.line }

    /// Words beside the colour and the sign.
    private var note: String? {
        switch state {
        case .sending, .sent: isOver ? "Submitted" : "Your answer"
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
        case .sent: Image(systemName: isOver ? "lock.fill" : "paperplane.fill").foregroundStyle(Palette.muted)
        case .late: Image(systemName: "clock").foregroundStyle(Palette.muted)
        default: EmptyView()
        }
    }
}

/// The pause between two questions: that the answer is in, or that the question was missed, and that the next one is coming.
/// Neither green nor red, and neither tick nor cross: nothing here may look like right or wrong.
private struct QuizPauseCard: View {
    var kind: QuizPlay.Pause
    var words: (title: String, text: String, next: String)
    /// The pause, by the time the screen counts by.
    var from: Int64
    var until: Int64
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shakes = 0

    private var isMiss: Bool { kind == .missed }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: isMiss ? "hourglass" : "lock.fill").font(.system(size: 17, weight: .semibold)).foregroundStyle(Palette.canvas)
                    .symbolEffect(.wiggle, value: shakes)
                    .frame(width: 40, height: 40).background(isMiss ? Palette.goldDeep : Palette.ink, in: Circle())
                VStack(alignment: .leading, spacing: 2) {
                    Text(words.title).font(.headline).foregroundStyle(Palette.ink)
                    Text(words.text).font(.subheadline).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true)
                }
            }
            HStack(spacing: 8) {
                Text(words.next).font(.footnote.weight(.semibold)).foregroundStyle(Palette.ink)
                dots
            }
            QuizTicking(every: reduceMotion ? 0.5 : 0.05) { now in
                let done = 1 - QuizClock.share(from: from, to: until, now: now)
                Capsule().fill(Palette.line).frame(height: 8)
                    .overlay(alignment: .leading) { GeometryReader { Capsule().fill(Palette.gold).frame(width: $0.size.width * done) } }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(isMiss ? Palette.gold.opacity(0.16) : .clear, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay { RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(isMiss ? Palette.gold.opacity(0.7) : Palette.line, lineWidth: 1.5) }
        .padding(.bottom, 4)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(words.title). \(words.text) \(words.next).")
        .onAppear { if isMiss, !reduceMotion { shakes += 1 } }
    }

    /// Three dots that take turns, for as long as something is on its way.
    private var dots: some View {
        TimelineView(.animation(minimumInterval: 0.05, paused: reduceMotion)) { time in
            let turn = time.date.timeIntervalSinceReferenceDate * 2
            HStack(spacing: 4) {
                ForEach(0..<3, id: \.self) { place in
                    let up = reduceMotion ? 0 : max(0, sin((turn - Double(place) * 0.3) * .pi))
                    Circle().fill(Palette.ink).frame(width: 6, height: 6).opacity(0.35 + 0.65 * up).offset(y: -3 * up)
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// The lines under the options.
private struct QuizStatus: View {
    var question: QuizQuestion
    var play: QuizPlay

    var body: some View {
        QuizTicking(every: 0.25) { now in
            let lines = play.lines(now: now)
            VStack(spacing: 2) {
                Text(lines.first ?? "")
                // Its room is always there, so that nothing moves in the pause.
                Text(lines.count > 1 ? lines[1] : " ").accessibilityHidden(lines.count < 2)
            }
            .font(.footnote.weight(.medium)).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
        }
    }
}
