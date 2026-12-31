import SwiftUI

// Daura Live Quiz: the card on Learn, and the screens before a round. Everything opens in one cover over the app
// (`QuizScreen`), from the card, a reminder or daura://quiz, and starts with what the moment calls for.

enum QuizLook {
    /// The green behind white words, dark in both themes.
    static let green = Color(red: 0.122, green: 0.392, blue: 0.220)
    static let red = Palette.adaptive(light: UIColor(red: 0.62, green: 0.16, blue: 0.13, alpha: 1), dark: UIColor(red: 0.96, green: 0.52, blue: 0.47, alpha: 1))
    static let width: CGFloat = 620
    static let organiser = "Taking part is free. The organiser of Daura Live Quiz runs this contest and gives the prize. Apple is not a sponsor of it and is not involved in it in any way."
}

/// Shows again each second, for what counts down.
struct QuizTicking<Content: View>: View {
    var every = 1.0
    @ViewBuilder var content: (Int64) -> Content
    @Environment(\.quizNow) private var now
    var body: some View { TimelineView(.periodic(from: .now, by: every)) { _ in content(now()) } }
}

// MARK: - The card

extension View {
    /// Asks the server while the page with the card is on the screen, also when there is no card or it is not scrolled to.
    func followsQuiz() -> some View { modifier(QuizFollowing()) }
}

private struct QuizFollowing: ViewModifier {
    @Environment(\.scenePhase) private var phase

    func body(content: Content) -> some View {
        content.task(id: phase) { if phase != .background, QuizStore.shared.isAllowed { await QuizStore.shared.follow() } }
    }
}

/// Last on the Learn tab; on iPad, whose sidebar has no such page, last on Learn Salah. It changes with the time. The page follows the quiz for it.
struct QuizCard: View {
    @State private var store = QuizStore.shared
    @Environment(\.dynamicTypeSize) private var textSize

    static var isShown: Bool { QuizStore.shared.moment != .hidden }

    var body: some View {
        QuizTicking { now in
            if let round = invitation { QuizInvitation(round: round, last: last) } else { card(store.moment, now) }
        }
    }

    @ViewBuilder private func card(_ moment: QuizMoment, _ now: Int64) -> some View {
        switch moment {
        case .hidden: EmptyView()
        case .unplanned:
            HeroCard(patternOffset: CGSize(width: 160, height: -30)) {
                Text(store.title).font(.title3.weight(.bold)).accessibilityAddTraits(.isHeader)
                Text(Self.noDate).font(.subheadline).opacity(0.88)
                if let last { link("See the last results") { store.open(results: last) } }
                // The way to delete it must not wait for the next quiz.
                if store.hasToken { link("My enrollment") { store.open() } }
            }
            .fixedSize(horizontal: false, vertical: true)
        case .open(let round):
            HeroCard {
                HStack(spacing: 14) {
                    Image(systemName: "trophy.fill").font(.system(size: 21)).foregroundStyle(Palette.greenDeep)
                        .frame(width: 52, height: 52).background(Palette.goldOnGreen, in: Circle()).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(store.title).font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                        Text(QuizDate.coming(round.startsAt)).font(.subheadline)
                    }
                }
                Text("\(store.next?.round?.questions ?? 0) questions on Learn Salah. Everyone plays at the same time.").font(.subheadline).padding(.top, 8)
                let isClosed = now >= round.registerClosesAt
                let name = store.named[round.id]
                pill(name != nil ? "Details" : isClosed ? "How to play" : "Enroll for Quiz", wide: true) { store.open() }.padding(.vertical, 6)
                Text(name.map { "Enrolled as \($0), to just play. Join \(QuizDate.comingShort(round.joinOpensAt))." } ?? "Not enrolling? Join \(QuizDate.comingShort(round.joinOpensAt)) and just play.")
                    .font(.footnote).opacity(0.85).multilineTextAlignment(.center).frame(maxWidth: .infinity)
                also
                if let last { link("See the last results") { store.open(results: last) } }
            }
            .fixedSize(horizontal: false, vertical: true)
        case .registered(let round, let enrolled):
            small(enrolled ? "You’re in the prize round" : "You’re enrolled",
                  enrolled ? "Starts in \(QuizDate.wait(until: round.startsAt, now: now))"
                      : store.isApproving(round.id) ? "Your prize place is confirmed in about a minute" : "Waiting for approval", "Details",
                  last: last) { store.open() }
        case .joining(let round, let registered, let joined):
            let left = QuizClock.seconds(until: round.startsAt, now: now)
            small("Starts in \(QuizClock.text(left))",
                  !registered ? "Just play, without the prize" : joined > 0 ? players(joined) : QuizDate.coming(round.startsAt), "Join", isNow: true,
                  spoken: "Starts in \(QuizClock.spoken(left))") {
                store.join(round.id)
                store.open()
            }
        case .playing(let round, let question, let total):
            running(question, of: total, "Return") {
                store.join(round)
                store.open()
            }
        case .late(let round, let registered, let question, let total):
            running(question, of: total, "Join late") {
                // Enrolled, there is nothing to ask. Others give a name first.
                if registered { store.join(round.id) }
                store.open()
            }
        case .missed(let next, let registered):
            small("Quiz is on", next.map { "Next one: \(QuizDate.comingDay($0.startsAt, inSentence: true))" } ?? "Joining has closed",
                  next == nil ? nil : registered ? "Details" : "Enroll") { store.open() }
        case .finished(let results, let next):
            small("See who won", next.map { "Next one: \(QuizDate.comingDay($0.startsAt, inSentence: true))" } ?? "The quiz is over", "Results",
                  register: next.flatMap { now < $0.registerClosesAt && !isRegistered($0) ? $0 : nil }) { store.open(results: results) }
        case .cancelled(let next, let registered):
            small("This quiz is cancelled", next.map { "Next one: \(QuizDate.comingDay($0.startsAt, inSentence: true))" } ?? Self.noDate,
                  next == nil ? nil : registered ? "Details" : "Enroll") { store.open() }
        }
    }

    /// Also in place of who won the last quiz, which stays a link.
    private var invitation: QuizTarget? {
        switch store.moment {
        case .open, .finished: store.invitation
        default: nil
        }
    }

    static let noDate = "The next date will be announced here"

    /// The card has the date of the quiz registered for already.
    private var tellsOfLater: Bool {
        switch store.moment {
        case .missed(_, true), .cancelled(_, true): true
        default: false
        }
    }

    @ViewBuilder private var also: some View {
        if !tellsOfLater, let other = store.next?.alsoRegistered {
            Label("You are also enrolled for \(QuizDate.comingDay(other.startsAt, inSentence: true))", systemImage: "checkmark.circle").font(.footnote.weight(.medium)).opacity(0.9)
                .fixedSize(horizontal: false, vertical: true).padding(.top, 4)
        }
    }

    private var last: String? { store.next.flatMap { QuizMoment.results(store.now, $0, store.memory)?.id } }

    private func isRegistered(_ round: QuizTarget) -> Bool {
        round.id == store.next?.round?.id ? store.next?.me?.registered ?? false : store.next?.me?.followingRegistered ?? false
    }

    /// While the quiz runs: how far it is, and the way in.
    private func running(_ question: Int, of total: Int, _ action: String, tap: @escaping () -> Void) -> some View {
        HeroCard(patternOffset: CGSize(width: 160, height: -30)) {
            let isLarge = textSize.isAccessibilitySize
            let line = isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 12))
            line {
                Text("Quiz is on").font(.title3.weight(.bold)).accessibilityAddTraits(.isHeader)
                if !isLarge { Spacer(minLength: 0) }
                Text("Question \(question) of \(total)").font(.subheadline.monospacedDigit()).opacity(0.88)
            }
            QuizProgress(question: question, total: total).padding(.vertical, 8)
            line {
                Text(QuizProgress.left(question, of: total)).font(.subheadline.weight(.medium).monospacedDigit())
                if !isLarge { Spacer(minLength: 0) }
                pill(action, isNow: true, tap: tap)
            }
            also
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func small(_ title: String, _ line: String, _ action: String?, isNow: Bool = false, spoken: String? = nil, last: String? = nil,
                       register: QuizTarget? = nil, tap: @escaping () -> Void) -> some View {
        HeroCard(patternOffset: CGSize(width: 160, height: -30)) {
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12)) : AnyLayout(HStackLayout(spacing: 12))
            layout {
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.title3.weight(.bold).monospacedDigit()).accessibilityLabel(spoken ?? title).accessibilityAddTraits(.isHeader)
                    Text(line).font(.subheadline).opacity(0.88)
                }
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                if let action { pill(action, isNow: isNow, tap: tap) }
            }
            also
            if let last { link("See the last results") { store.open(results: last) } }
            if let register { link("Enroll for the next one") { store.open(register: register) } }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func pill(_ title: String, wide: Bool = false, isNow: Bool = false, tap: @escaping () -> Void) -> some View {
        Button(action: tap) {
            Text(title).font(.headline).multilineTextAlignment(.center).foregroundStyle(Palette.greenDeep)
                .padding(.horizontal, 20).frame(maxWidth: wide ? .infinity : nil, minHeight: 46)
                .background(isNow ? Palette.goldOnGreen : .white, in: Capsule())
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    private func link(_ title: String, tap: @escaping () -> Void) -> some View {
        Button(action: tap) {
            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldOnGreen).underline().frame(minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// One part for each question: those that were, the one that is on, and those that are left.
struct QuizProgress: View {
    var question: Int
    var total: Int

    static func left(_ question: Int, of total: Int) -> String {
        let left = max(0, total - question)
        return left == 0 ? "Last question" : "\(left) question\(left == 1 ? "" : "s") left"
    }

    var body: some View {
        // With very many the gaps would leave nothing of the parts.
        HStack(spacing: total > 30 ? 1 : 3) {
            ForEach(1...max(1, total), id: \.self) { number in
                Capsule().fill(number == question ? Palette.goldOnGreen : .white.opacity(number < question ? 0.6 : 0.2))
            }
        }
        .frame(height: 7)
        .accessibilityHidden(true)
    }
}

/// For someone an admin has put on the list: one tap registers them, and never without it.
private struct QuizInvitation: View {
    var round: QuizTarget
    var last: String?
    @State private var store = QuizStore.shared
    @State private var isBusy = false
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var error: String?

    var body: some View {
        let isLarge = textSize.isAccessibilitySize
        let line = isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 14))
        return HeroCard {
            line {
                Image(systemName: "envelope.open.fill").font(.system(size: 21)).foregroundStyle(Palette.greenDeep)
                    .frame(width: 52, height: 52).background(Palette.goldOnGreen, in: Circle()).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text("You’re invited to the prize round").font(.title3.weight(.bold)).accessibilityAddTraits(.isHeader)
                    Text("\(store.title), \(QuizDate.coming(round.startsAt, inSentence: true))").font(.subheadline)
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            line {
                VStack(alignment: .leading, spacing: 2) {
                    Text(store.name).font(.headline)
                    Text(store.email).font(.footnote).opacity(0.88)
                }
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
                Button { store.open(register: round, details: true) } label: {
                    Text("Change").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldOnGreen).frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain).accessibilityLabel("Change name or email")
            }
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(.white.opacity(0.12), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.top, 8)
            Button { Task { await confirm() } } label: {
                ZStack {
                    Text("Confirm my place").font(.headline).multilineTextAlignment(.center).foregroundStyle(Palette.greenDeep).opacity(isBusy ? 0 : 1)
                    if isBusy { ProgressView().tint(Palette.greenDeep) }
                }
                .padding(.horizontal, 20).frame(maxWidth: .infinity, minHeight: 46).background(.white, in: Capsule()).contentShape(Capsule())
            }
            .buttonStyle(.plain).disabled(isBusy).padding(.top, 6)
            if let error { Text(error).font(.footnote.weight(.semibold)).fixedSize(horizontal: false, vertical: true) }
            Button { withAnimation { store.decline(round) } } label: {
                Text("Not this time").font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain).disabled(isBusy)
            if let last {
                Button { store.open(results: last) } label: {
                    Text("See the last results").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldOnGreen).underline().frame(minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func confirm() async {
        (isBusy, error) = (true, nil)
        defer { isBusy = false }
        do {
            try await store.register(round, name: store.name)
            await store.allowNotifications()
        } catch {
            // The email has to be confirmed again.
            if (error as? QuizError)?.code == "unauthorized" { store.open(register: round, details: true) } else { self.error = error.localizedDescription }
        }
    }
}

func players(_ count: Int) -> String { count == 1 ? "1 player has joined" : "\(count) players have joined" }

// MARK: - The cover

enum QuizStep: Hashable {
    case choose(QuizTarget), register(QuizTarget), code(QuizTarget), rename(QuizTarget), rules
    /// Enrolling with a name only, or changing that name.
    case name(QuizTarget)
    /// `number`: the step of registering it is.
    case reminders(QuizTarget, number: Int?)
    case review(QuizResults), lesson(String), chapter(Int)
}

extension QuizResults: Hashable {
    func hash(into hasher: inout Hasher) { hasher.combine(roundId) }
}

/// The same with the quiz's own time, for the pages.
@MainActor extension QuizDate {
    static func near(_ time: Int64) -> String? { near(time, now: QuizStore.shared.now) }
    static func comingDay(_ time: Int64, inSentence: Bool = false) -> String { comingDay(time, now: QuizStore.shared.now, inSentence: inSentence) }
    static func coming(_ time: Int64, inSentence: Bool = false) -> String { coming(time, now: QuizStore.shared.now, inSentence: inSentence) }
    static func comingShort(_ time: Int64) -> String { comingShort(time, now: QuizStore.shared.now) }
    static func comingOn(_ time: Int64) -> String { comingOn(time, now: QuizStore.shared.now) }
}

/// What someone typed while registering, kept from step to step.
@MainActor @Observable
final class QuizDraft {
    var name = QuizStore.shared.name
    var email = QuizStore.shared.email
    var code = ""

    /// Someone new to the quiz who is signed in to Family finds those details here, to change or to send. Nothing else of Family goes to the quiz.
    init() {
        guard !QuizStore.shared.hasToken, FamilySession.shared.isParent else { return }
        if name.isEmpty { name = QuizName.first(of: FamilySession.shared.parentName) }
        if email.isEmpty { email = QuizName.email(FamilySession.shared.info?.account?.email) }
    }

    var nameError: String?
    /// The address the last code went to, and when. A code works for ten minutes.
    var sentTo: String?
    var sentAt = Date.distantPast

    var trimmedName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
    var trimmedEmail: String { email.trimmingCharacters(in: .whitespacesAndNewlines) }
    var hasCode: Bool { sentTo == trimmedEmail && Date().timeIntervalSince(sentAt) < 600 }
}

struct QuizScreen: View {
    @State private var store = QuizStore.shared
    @State private var path: [QuizStep] = []
    @State private var draft = QuizDraft()
    @State private var moment = QuizStore.shared.moment
    /// The results stay on the screen, though the card goes on to the next round.
    @State private var results: String?
    @State private var hasAsked = false

    var body: some View {
        NavigationStack(path: $path) {
            root
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    if !isLive {
                        ToolbarItem(placement: .cancellationAction) {
                            Button { store.close() } label: { Label("Close", systemImage: "xmark") }
                        }
                    }
                }
                .toolbarVisibility(isLive ? .hidden : .automatic, for: .navigationBar)
                .navigationDestination(for: QuizStep.self, destination: step)
        }
        .environment(draft)
        .tint(Palette.green)
        .task { await store.follow() }
        .task {
            while !Task.isCancelled {
                look()
                try? await Task.sleep(for: .milliseconds(400))
            }
        }
        .onChange(of: store.live.play.phase, initial: true) { _, phase in
            guard store.live.round != nil else { return }
            path = []
            if phase == .finished {
                results = store.live.round
                store.leave()
            }
        }
        .onAppear {
            if let asked = store.askedResults { results = asked }
            if let round = store.askedRegister { path = store.asksDetails ? [.register(round)] : [.choose(round)] }
            (store.askedResults, store.askedRegister, store.asksDetails) = (nil, nil, false)
            look()
        }
        .onChange(of: store.turns) {
            // A reminder to join, tapped with an old round's results open.
            if case .joining = store.moment, results != nil { (results, path) = (nil, []) }
        }
    }

    private var isLive: Bool { store.live.round != nil && results == nil }

    private func look() {
        let new = store.moment
        if case .finished(let id, _) = new, results == nil, store.live.round == nil, store.hasAsked { results = id }
        // Opened by a reminder or a link while the round this device joined goes on.
        if case .playing(let round, _, _) = new, store.live.round == nil, results == nil { store.join(round) }
        if new != moment { moment = new }
        if hasAsked != store.hasAsked { hasAsked = store.hasAsked }
    }

    @ViewBuilder private var root: some View {
        if let results {
            QuizResultsView(round: results, path: $path).id(results)
        } else if store.live.round != nil {
            QuizLiveView()
        } else {
            switch moment {
            case .open(let round): QuizChooseView(round: round, path: $path)
            case .registered(let round, let enrolled): QuizRegisteredView(round: round, isEnrolled: enrolled, isJoining: false, path: $path)
            case .joining(let round, true, _):
                QuizRegisteredView(round: round, isEnrolled: store.next?.me?.enrolled ?? false, isJoining: true, path: $path)
            // One page, so that a name being typed stays when the quiz starts.
            case .joining(let round, _, _), .late(let round, _, _, _): QuizJoinView(round: round, moment: moment)
            case .missed(let next?, true), .cancelled(let next?, true):
                QuizRegisteredView(round: next, isEnrolled: store.next?.me?.rounds?.first { $0.id == next.id }?.enrolled ?? false, isJoining: false, path: $path)
            case .missed(let next?, false): QuizChooseView(round: next, notice: "The quiz is on now, and joining has closed. \(ofNext(next))", path: $path)
            case .cancelled(let next?, false): QuizChooseView(round: next, notice: "This quiz is cancelled. \(ofNext(next))", path: $path)
            case .missed: QuizMessageView(symbol: "clock", title: "The quiz is on", text: "Joining has closed. The next date will be announced in Learn.")
            case .cancelled: QuizMessageView(symbol: "calendar.badge.exclamationmark", title: "This quiz is cancelled", text: "The next date will be announced in Learn.")
            case .unplanned: QuizUnplannedView(path: $path)
            case .playing, .finished: LoadingState(text: "Opening the quiz…").dauraScreen()
            case .hidden:
                if store.next == nil, !hasAsked { LoadingState(text: "Looking for the next quiz…").dauraScreen() } else if store.next == nil {
                    QuizMessageView(symbol: "wifi.slash", title: "The quiz could not be reached", text: "Check your internet connection. This page goes on by itself when it is back.")
                } else {
                    QuizMessageView(symbol: "calendar", title: "No quiz at the moment", text: "The next date will be announced in Learn.")
                }
            }
        }
    }

    private func ofNext(_ round: QuizTarget) -> String { store.named[round.id] == nil ? "You can enroll for the next one." : "You are enrolled for the next one." }

    @ViewBuilder private func step(_ step: QuizStep) -> some View {
        switch step {
        case .choose(let round): QuizChooseView(round: round, path: $path)
        case .register(let round): QuizRegisterView(round: round, path: $path)
        case .code(let round): QuizCodeView(round: round, path: $path)
        case .rename(let round): QuizRenameView(round: round)
        case .name(let round): QuizNameOnlyView(round: round, path: $path)
        case .reminders(let round, let number): QuizRemindersView(round: round, number: number, path: $path)
        case .rules: QuizRulesView()
        case .review(let results): QuizReviewView(results: results, path: $path)
        case .lesson(let id): SalahTopicView(id: id)
        case .chapter(let number): SalahChapterView(chapter: SalahBook.chapters[number - 1])
        }
    }
}

extension QuizStore {
    func open(results: String? = nil, register: QuizTarget? = nil, details: Bool = false) {
        guard isAllowed else { return }
        (askedResults, askedRegister, asksDetails) = (results, register, details)
        isShown = true
    }

    func close() {
        if live.round != nil { leave() }
        isShown = false
    }
}

// MARK: - Parts

/// A page of cards with its buttons at the foot.
struct QuizPage<Content: View, Foot: View>: View {
    var title: String
    /// The part with this id stays in view over the keyboard and the foot.
    var typing: String?
    @ViewBuilder var content: Content
    @ViewBuilder var foot: Foot
    @Environment(\.dynamicTypeSize) private var textSize
    /// Very large buttons would cover half of the page, so there they are the end of it.
    private var isFootFixed: Bool { !textSize.isAccessibilitySize && Foot.self != EmptyView.self }

    var body: some View {
        ScrollViewReader { reader in page.onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { _ in
            if let typing { withAnimation { reader.scrollTo(typing, anchor: .bottom) } }
        }
        .onChange(of: typing) { if let typing { withAnimation { reader.scrollTo(typing, anchor: .bottom) } } } }
    }

    private var page: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                content
                if !isFootFixed { VStack(spacing: 10) { foot }.frame(maxWidth: .infinity) }
            }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollDismissesKeyboard(.interactively)
        .readableWidth(QuizLook.width)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if isFootFixed {
                VStack(spacing: 10) { foot }
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .readableBar(QuizLook.width)
                    .background(Palette.canvas)
            }
        }
        .dauraScreen(readable: false)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// The main button of a page; it waits while its work is under way.
struct QuizButton: View {
    var title: String
    var isBusy = false
    var action: () -> Void

    init(_ title: String, isBusy: Bool = false, action: @escaping () -> Void) { (self.title, self.isBusy, self.action) = (title, isBusy, action) }

    var body: some View {
        Button(action: action) {
            ZStack {
                Text(title).multilineTextAlignment(.center).opacity(isBusy ? 0 : 1)
                if isBusy { ProgressView().tint(.white) }
            }
            .font(.headline)
            .frame(maxWidth: .infinity, minHeight: 30)
        }
        .primaryActionStyle()
        .tint(QuizLook.green)
        .disabled(isBusy)
        .accessibilityLabel(isBusy ? "\(title), please wait" : title)
    }
}

struct QuizSoftButton: View {
    var title: String
    var action: () -> Void
    init(_ title: String, action: @escaping () -> Void) { (self.title, self.action) = (title, action) }

    var body: some View {
        Button(action: action) {
            Text(title).font(.headline).foregroundStyle(Palette.green)
                .frame(maxWidth: .infinity, minHeight: 50)
                .background(Palette.green.opacity(0.12), in: Capsule())
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// A line with a tick, or a cross for what is not given. The sign is read out too.
struct QuizPoint: View {
    var text: String
    var isYes = true

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Image(systemName: isYes ? "checkmark" : "xmark").font(.subheadline.weight(.semibold)).foregroundStyle(isYes ? Palette.green : Palette.muted)
                .accessibilityHidden(true)
            Text(text).font(.subheadline).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
        }
    }
}

struct QuizErrorText: View {
    var text: String?
    var body: some View {
        if let text {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Image(systemName: "exclamationmark.circle.fill").accessibilityHidden(true)
                Text(text).fixedSize(horizontal: false, vertical: true)
            }
            .font(.subheadline).foregroundStyle(QuizLook.red)
            .onAppear { AccessibilityNotification.Announcement(text).post() }
            .id(text)
        }
    }
}

struct QuizNameCard: View {
    @Binding var name: String
    var note: String
    var error: String?
    /// Goes on to the next field, where there is one.
    var next: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Your name in the quiz").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).accessibilityHidden(true)
            TextField("Name", text: $name)
                .quizField()
                .textContentType(.nickname)
                .textInputAutocapitalization(.words)
                .autocorrectionDisabled()
                .submitLabel(next == nil ? .done : .next)
                .onSubmit { next?() }
                .accessibilityLabel("Your name in the quiz")
                .onChange(of: name) { _, new in if new.count > QuizName.longest { name = String(new.prefix(QuizName.longest)) } }
            QuizErrorText(text: error)
            Text(note).font(.footnote).foregroundStyle(Palette.muted)
        }
        .card()
    }
}

extension View {
    func quizField() -> some View {
        self.padding(.horizontal, 14).frame(minHeight: 50)
            .background(Palette.canvas.opacity(0.5), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Palette.adaptive(light: .systemGray2, dark: .systemGray2)) }
    }
}

/// Where registering stands: Step 1 of 3.
private struct QuizSteps: View {
    var number: Int
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Step \(number) of 3").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
            HStack(spacing: 6) { ForEach(1...3, id: \.self) { Capsule().fill($0 <= number ? Palette.gold : Palette.line).frame(height: 6) } }.accessibilityHidden(true)
        }
    }
}

private struct QuizHeading: View {
    var title: String
    var text: String?
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.title2.weight(.bold)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            if let text { Text(text).foregroundStyle(Palette.muted) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

struct QuizMessageView: View {
    var symbol: String
    var title: String
    var text: String
    @State private var store = QuizStore.shared

    var body: some View {
        ContentUnavailableView { Label(title, systemImage: symbol) } description: { Text(text) } actions: {
            Button("Close") { store.close() }.primaryActionStyle().tint(QuizLook.green)
        }
        .dauraScreen()
        .navigationTitle(store.title)
    }
}

extension EnvironmentValues {
    /// The language of the questions on this screen.
    @Entry var quizLanguage = SalahLanguage.english
    /// The time the screen counts by: the server's, and in the demo the device's own.
    @Entry var quizNow: @MainActor () -> Int64 = { QuizStore.shared.now }
}

/// The language of the questions: a choice, or plain words where only one is allowed.
struct QuizLanguageChoice: View {
    var languages: [String]?
    var isOnGreen = false
    @State private var store = QuizStore.shared

    var body: some View {
        let allowed = QuizLanguages.read(languages)
        if allowed.count == 1 {
            Text("Quiz language: \(QuizLanguages.name(allowed[0]))").font(.subheadline.weight(.semibold))
        } else {
            VStack(alignment: .leading, spacing: 10) {
                Text("Quiz language").font(.subheadline.weight(.semibold))
                Picker("Quiz language", selection: Binding(get: { store.language(languages) }, set: { store.choose($0) })) {
                    ForEach(allowed) { Text($0.name).tag($0).accessibilityLabel(QuizLanguages.name($0)) }
                }
                .pickerStyle(.segmented)
                .environment(\.colorScheme, isOnGreen ? .dark : colours)
                Text("Questions and answers will be in this language.").font(.footnote).foregroundStyle(isOnGreen ? .white.opacity(0.85) : Palette.muted)
            }
        }
    }

    @Environment(\.colorScheme) private var colours
}

/// "This quiz is in English.", once, to someone who chose another language before.
private struct QuizLanguageNews<Content: View>: View {
    var round: QuizTarget
    /// What stands under it.
    @ViewBuilder var content: Content
    @State private var news: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if let news { Label(news, systemImage: "globe").font(.subheadline).foregroundStyle(Palette.goldDeep) }
            content
        }
            // The round known from before may give way to another while the page is open.
            .onChange(of: round, initial: true) { old, now in
                if let new = QuizStore.shared.languageNews(now) { news = new } else if old.id != now.id { news = nil }
            }
    }
}

/// For someone registered before, while they are in no coming round.
private struct QuizDeleteButton: View {
    @State private var store = QuizStore.shared
    @State private var asks = false
    @State private var isBusy = false
    @State private var error: String?

    var body: some View {
        VStack(spacing: 8) {
            Button("Delete my enrollment") { asks = true }
                .font(.subheadline).foregroundStyle(QuizLook.red).frame(maxWidth: .infinity, minHeight: 44).disabled(isBusy)
                .confirmationDialog("Delete your enrollment?", isPresented: $asks, titleVisibility: .visible) {
                    Button("Delete my enrollment", role: .destructive) {
                        Task {
                            (isBusy, error) = (true, nil)
                            do { try await store.deletePlayer() } catch { self.error = error.localizedDescription }
                            isBusy = false
                        }
                    }
                    Button("Keep it", role: .cancel) {}
                } message: { Text("This removes your name, email and answers from Daura for good.") }
            QuizErrorText(text: error)
        }
    }
}

/// On, and no quiz planned.
private struct QuizUnplannedView: View {
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared

    var body: some View {
        QuizPage(title: store.title) {
            HeroCard {
                VStack(spacing: 6) {
                    Text("No date yet").font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                    Text(QuizCard.noDate).font(.subheadline)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
            }
            if store.hasToken {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Your email is confirmed").font(.headline).foregroundStyle(Palette.ink)
                    Text(store.name).foregroundStyle(Palette.ink)
                    Text(store.email).font(.subheadline).foregroundStyle(Palette.ink)
                    Text("When the next quiz has a date, you can enroll for it with one tap.").font(.footnote).foregroundStyle(Palette.muted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()
                QuizDeleteButton()
            }
            QuizDemoButton()
            QuizRulesLink()
        } foot: { EmptyView() }
    }
}

/// The rules, when there are some, and who runs the contest.
struct QuizRulesLink: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if QuizStore.shared.next?.rules != nil {
                NavigationLink(value: QuizStep.rules) {
                    HStack {
                        Label("Prize rules", systemImage: "doc.text").font(.body.weight(.medium)).foregroundStyle(Palette.ink)
                        Spacer()
                        Chevron()
                    }
                    .card(padding: 14, radius: 18)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            Text(QuizLook.organiser).font(.footnote).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4)
        }
    }
}

struct QuizRulesView: View {
    @State private var store = QuizStore.shared

    var body: some View {
        QuizPage(title: "Prize rules") {
            if let rules = store.next?.rules {
                QuizWords(rules, size: .small).foregroundStyle(Palette.ink).textSelection(.enabled).card()
                    .environment(\.quizLanguage, store.language(nil))
            }
            Text(QuizLook.organiser).font(.subheadline).foregroundStyle(Palette.ink).card()
        } foot: { EmptyView() }
    }
}

// MARK: - How do you want to play?

struct QuizChooseView: View {
    enum Part { case enrollment, heading, prize, justPlay }
    /// Someone enrolled with a name only finds that first, in place of the question and of the way to just play.
    static func parts(isNamed: Bool) -> [Part] { isNamed ? [.enrollment, .prize] : [.heading, .prize, .justPlay] }

    var round: QuizTarget
    var notice: String?
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared
    @State private var isBusy = false
    @State private var error: String?

    var body: some View {
        QuizTicking(every: 5) { now in
            let isClosed = now >= round.registerClosesAt, name = store.named[round.id]
            QuizPage(title: store.title) {
                // About the quiz of now, which is another one.
                if name != nil { noticeLine }
                ForEach(Self.parts(isNamed: name != nil), id: \.self) { part in
                    switch part {
                    case .enrollment: QuizNameOnlyCard(round: round, name: name ?? "", path: $path).id(round.id)
                    case .heading: QuizHeading(title: "How do you want to play?", text: QuizNameOnlyCard.when(round))
                    case .prize:
                        QuizLanguageNews(round: round) {
                            if name == nil { noticeLine }
                            prize(isClosed)
                        }
                    case .justPlay: justPlay
                    }
                }
                Label("Questions in \(QuizLanguages.read(round.languages).map(QuizLanguages.name).formatted(.list(type: .or).locale(Locale(identifier: "en_GB")))).", systemImage: "globe")
                    .font(.subheadline).foregroundStyle(Palette.ink).padding(.horizontal, 4)
                // Not at the foot, where it would cover a button.
                Text(isClosed ? "Enrolling has closed. You can still join \(QuizDate.comingShort(round.joinOpensAt)) and just play."
                    : "Enrolling closes at \(QuizDate.clock(round.registerClosesAt)) \(QuizDate.comingOn(round.registerClosesAt)). After that you can still join and just play.")
                    .font(.subheadline).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4)
                QuizDemoButton()
                QuizRulesLink()
                if store.hasToken { QuizDeleteButton() }
            } foot: { EmptyView() }
        }
    }

    @ViewBuilder private var noticeLine: some View {
        if let notice { Label(notice, systemImage: "info.circle").font(.subheadline).foregroundStyle(Palette.goldDeep) }
    }

    /// The email was confirmed for an earlier round, so nothing has to be typed.
    private var isKnown: Bool { store.hasToken && !store.name.isEmpty }

    private var isInvited: Bool { store.next?.invitation(store.now)?.id == round.id }

    private func prize(_ isClosed: Bool) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label { Text("Play for the prize") } icon: { Image(systemName: "trophy").foregroundStyle(Palette.goldDeep) }
                .font(.title3.weight(.bold)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            QuizPoint(text: isKnown ? "Your email \(store.email) is confirmed. If you win, we contact you there." : "Confirm your email with a code. If you win, we contact you there.")
            QuizPoint(text: isInvited ? "You’re invited: you are approved about a minute after you confirm" : "An admin then approves you for the prize round")
            QuizPoint(text: "Once approved, you can win 1st, 2nd or 3rd place")
            Text("Enrolling alone does not put you in the prize round.").font(.footnote).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true)
            QuizErrorText(text: error)
            QuizButton(isClosed ? "Enrolling has closed" : isKnown ? "Enroll as \(store.name)" : "Enroll with email", isBusy: isBusy) {
                if isKnown { Task { await register() } } else { path.append(.register(round)) }
            }
            .disabled(isClosed)
            if isKnown, !isClosed {
                Button("Use another name or email") { path.append(.register(round)) }.font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 30)
            }
        }
        .card(padding: 18)
        .overlay { RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Palette.green, lineWidth: 2) }
    }

    private var justPlay: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label { Text("Just play") } icon: { Image(systemName: "person.2").foregroundStyle(Palette.green) }
                .font(.title3.weight(.bold)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            QuizPoint(text: "No email needed")
            QuizPoint(text: "Same questions, and your own report card")
            QuizPoint(text: "You cannot win a place", isYes: false)
            QuizSoftButton("Enroll with name only") { path.append(.name(round)) }
            // Set before there was a name to give.
            if !store.reminders(for: round).isEmpty {
                Divider()
                QuizReminderLine(round: round, path: $path)
            }
        }
        .card(padding: 18)
    }

    private func register() async {
        isBusy = true
        defer { isBusy = false }
        do {
            try await store.register(round, name: store.name)
            path.append(.reminders(round, number: nil))
        } catch {
            // A token that is no longer good: the email is confirmed again.
            if (error as? QuizError)?.code == "unauthorized" { path.append(.register(round)) } else { self.error = error.localizedDescription }
        }
    }
}

/// An enrollment with a name only: what it is, its reminders, and the way to delete either.
private struct QuizNameOnlyCard: View {
    var round: QuizTarget
    var name: String
    @Binding var path: [QuizStep]
    @Environment(QuizDraft.self) private var draft
    @State private var store = QuizStore.shared
    @State private var asksEnrollment = false
    @State private var asksReminders = false

    static func when(_ round: QuizTarget) -> String {
        "\(QuizDate.coming(round.startsAt)) your time. Everyone gets the same \(QuizStore.shared.next?.round?.questions ?? 0) questions."
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 14) {
                Image(systemName: "person.crop.circle.badge.checkmark").font(.title2).foregroundStyle(Palette.green).accessibilityHidden(true)
                Text("Enrolled as \(name)").font(.title3.weight(.bold)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                Button("Change") { path.append(.name(round)) }.font(.subheadline.weight(.semibold)).accessibilityLabel("Change name or language")
            }
            Text(Self.when(round)).font(.subheadline).foregroundStyle(Palette.muted)
            QuizPoint(text: "Join \(QuizDate.comingShort(round.joinOpensAt)), just to play")
            QuizPoint(text: "You cannot win a place", isYes: false)
            Divider()
            QuizReminderLine(round: round, path: $path)
            Divider()
            VStack(spacing: 0) {
                if !store.reminders(for: round).isEmpty {
                    delete("Delete reminders") { asksReminders = true }
                        .confirmationDialog("Delete your reminders?", isPresented: $asksReminders, titleVisibility: .visible) {
                            Button("Delete reminders", role: .destructive) { Task { await store.stopReminders(for: round.id) } }
                            Button("Keep them", role: .cancel) {}
                        } message: { Text("You stay enrolled, but no reminder comes for this quiz. \(Self.calendar)") }
                }
                delete("Delete enrollment") { asksEnrollment = true }
                    .confirmationDialog("Delete your enrollment?", isPresented: $asksEnrollment, titleVisibility: .visible) {
                        Button("Delete enrollment", role: .destructive) {
                            Task {
                                await store.deleteNameOnly(for: round.id)
                                // As for someone who opens the quiz anew.
                                draft.name = QuizDraft().name
                            }
                        }
                        Button("Keep it", role: .cancel) {}
                    } message: {
                        Text((store.hasToken ? "Your enrollment and reminders for this quiz are removed. Your confirmed email stays." : "Your name and your reminders for this quiz are removed from this \(Device.name) and from Daura.")
                            + " This cannot be undone. \(Self.calendar)")
                    }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .card(padding: 18)
        .overlay { RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Palette.green, lineWidth: 2) }
    }

    /// Daura has no access to the calendar.
    private static let calendar = "If you added the quiz to your calendar, delete it there."

    private func delete(_ title: String, action: @escaping () -> Void) -> some View {
        Button(title, action: action).font(.subheadline).foregroundStyle(QuizLook.red).frame(maxWidth: .infinity, minHeight: 44)
    }
}

// MARK: - Registering

struct QuizRegisterView: View {
    var round: QuizTarget
    @Binding var path: [QuizStep]
    @Environment(QuizDraft.self) private var draft
    @State private var store = QuizStore.shared
    @State private var isBusy = false
    @State private var error: String?
    /// The button over the keyboard leaves no room to see this field while the name is typed.
    @FocusState private var isOnEmail: Bool
    private var canSend: Bool { QuizName.isPossible(draft.name) && draft.trimmedEmail.contains("@") }

    var body: some View {
        @Bindable var draft = draft
        QuizPage(title: "Enroll for Quiz", typing: isOnEmail ? "email" : nil) {
            QuizSteps(number: 1)
            QuizHeading(title: "Your name and email")
            QuizNameCard(name: $draft.name, note: "Other players see it if you win. First name or nickname only.", error: draft.nameError) { isOnEmail = true }
            VStack(alignment: .leading, spacing: 10) {
                Text("Your email").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).accessibilityHidden(true)
                TextField("name@example.com", text: $draft.email)
                    .quizField()
                    .textContentType(.emailAddress).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .focused($isOnEmail)
                    .submitLabel(.send)
                    .onSubmit { if canSend, !isBusy { Task { await send() } } }
                    .accessibilityLabel("Your email")
                QuizErrorText(text: error)
                Text("We send a code to check that it is yours, and contact you there if you win. Other players never see it.")
                    .font(.footnote).foregroundStyle(Palette.muted)
            }
            .card()
            .id("email")
            QuizLanguageChoice(languages: round.languages).foregroundStyle(Palette.ink).card()
            // All of it here: at the foot the button would cover these lines, or the email over the keyboard.
            VStack(spacing: 6) {
                Text("Your name, email and answers are sent to Daura. You can delete your enrollment at any time.")
                    .font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
                QuizButton(draft.hasCode ? "Continue" : "Send me a code", isBusy: isBusy) { Task { await send() } }
                    .disabled(!canSend).padding(.top, 6)
                Button("Just play, without email") { path = path.filter { if case .choose = $0 { true } else { false } } }
                    .font(.subheadline.weight(.semibold)).frame(minHeight: 44)
            }
            .frame(maxWidth: .infinity)
        } foot: { EmptyView() }
    }

    private func send() async {
        (error, draft.nameError) = (nil, nil)
        // Only the name was changed: the code in the inbox still works.
        if draft.hasCode { return path.append(.code(round)) }
        isBusy = true
        defer { isBusy = false }
        let email = draft.trimmedEmail
        do {
            try await store.sendCode(email: email)
            (draft.sentTo, draft.sentAt, draft.code) = (email, Date(), "")
            path.append(.code(round))
        } catch { self.error = error.localizedDescription }
    }
}

struct QuizCodeView: View {
    var round: QuizTarget
    @Binding var path: [QuizStep]
    @Environment(QuizDraft.self) private var draft
    @State private var store = QuizStore.shared
    @State private var isBusy = false
    @State private var isSending = false
    @State private var error: String?
    @State private var news: String?
    @FocusState private var isTyping: Bool
    @ScaledMetric(relativeTo: .title) private var size: CGFloat = 32

    var body: some View {
        @Bindable var draft = draft
        QuizPage(title: "Enroll for Quiz", typing: "code") {
            QuizSteps(number: 2)
            QuizHeading(title: "Enter your code")
            (Text("We sent a 6-digit code to ") + Text(verbatim: draft.sentTo ?? draft.trimmedEmail).bold().foregroundStyle(Palette.ink) + Text(". It works for 10 minutes."))
                .foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true)
            VStack(alignment: .leading, spacing: 10) {
                Text("Code").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).accessibilityHidden(true)
                TextField("000000", text: $draft.code)
                    .font(.system(size: size, weight: .bold).monospacedDigit()).tracking(6).multilineTextAlignment(.center)
                    .quizField()
                    .keyboardType(.numberPad).textContentType(.oneTimeCode)
                    .focused($isTyping)
                    .accessibilityLabel("6-digit code")
                    .onChange(of: draft.code) { _, new in
                        let digits = String(new.compactMap(\.wholeNumberValue).map(String.init).joined().prefix(6))
                        if digits != new { draft.code = digits }
                    }
                QuizErrorText(text: error)
            }
            .card()
            .id("code")
            VStack(alignment: .leading, spacing: 8) {
                Text("No email yet?").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink)
                Text(news ?? "Look in your spam folder, or check the address.").font(.footnote).foregroundStyle(Palette.muted)
                ViewThatFits(in: .horizontal) {
                    HStack { again; Spacer(); change }
                    VStack(alignment: .leading) { again; change }
                }
                .font(.subheadline.weight(.semibold))
            }
            .card()
        } foot: {
            QuizButton("Confirm", isBusy: isBusy) { Task { await confirm() } }.disabled(draft.code.count != 6)
        }
        .onAppear { isTyping = true }
    }

    private var again: some View { Button("Send a new code") { Task { await sendAgain() } }.disabled(isSending).frame(minHeight: 44) }
    private var change: some View {
        Button("Change email") {
            draft.sentTo = nil
            path.removeLast()
        }
        .frame(minHeight: 44)
    }

    private func sendAgain() async {
        isSending = true
        defer { isSending = false }
        let email = draft.sentTo ?? draft.trimmedEmail
        do {
            try await store.sendCode(email: email)
            (draft.sentTo, draft.sentAt, draft.code, error) = (email, Date(), "", nil)
            news = "A new code is on its way. Only the newest one works."
            AccessibilityNotification.Announcement(news ?? "").post()
        } catch { news = error.localizedDescription }
    }

    private func confirm() async {
        (isBusy, error) = (true, nil)
        defer { isBusy = false }
        do {
            try await store.register(round, name: draft.trimmedName, email: draft.sentTo ?? draft.trimmedEmail, code: draft.code)
            // Back leads to the start, not to a used code.
            path = [.reminders(round, number: 3)]
        } catch let failure as QuizError where failure.code == "bad_name" {
            draft.nameError = failure.localizedDescription
            path.removeLast()
        } catch { self.error = error.localizedDescription }
    }
}

struct QuizRenameView: View {
    var round: QuizTarget
    @State private var store = QuizStore.shared
    @State private var name = QuizStore.shared.name
    @State private var isBusy = false
    @State private var error: String?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        QuizPage(title: "Change name") {
            QuizNameCard(name: $name, note: "Other players see it if you win. First name or nickname only.", error: error)
        } foot: {
            QuizButton("Save", isBusy: isBusy) {
                Task {
                    (isBusy, error) = (true, nil)
                    do {
                        try await store.register(round, name: name.trimmingCharacters(in: .whitespacesAndNewlines))
                        dismiss()
                    } catch { self.error = error.localizedDescription }
                    isBusy = false
                }
            }
            .disabled(!QuizName.isPossible(name))
        }
    }
}

// MARK: - Enrolling with a name only

/// The name and the quiz language of someone who just plays, and then the reminders.
struct QuizNameOnlyView: View {
    var round: QuizTarget
    @Binding var path: [QuizStep]
    @Environment(QuizDraft.self) private var draft
    @Environment(\.dismiss) private var dismiss
    @State private var store = QuizStore.shared
    /// Enrolled before: this page only changes the name or the language.
    @State private var isChange = false
    @State private var isBusy = false
    @State private var error: String?

    var body: some View {
        @Bindable var draft = draft
        QuizPage(title: isChange ? "Change name" : "Enroll with name only") {
            QuizHeading(title: "Your name and language", text: "\(QuizDate.coming(round.startsAt)) your time.")
            QuizNameCard(name: $draft.name, note: "First name or nickname only. Other players see it if you are in the top three.", error: error)
            QuizLanguageChoice(languages: round.languages).foregroundStyle(Palette.ink).card()
            VStack(alignment: .leading, spacing: 12) {
                Text("You’re enrolling just to play").font(.headline).foregroundStyle(Palette.ink)
                QuizPoint(text: "Every question, and your own report card")
                QuizPoint(text: "You cannot win a place", isYes: false)
                Text("Your name is sent to Daura now, so that the organisers see who is coming. Your answers are sent as you play.").font(.footnote).foregroundStyle(Palette.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .card()
        } foot: {
            QuizButton(isChange ? "Save" : "Continue", isBusy: isBusy) {
                Task {
                    (isBusy, error) = (true, nil)
                    do {
                        try await store.enroll(name: draft.trimmedName, for: round)
                        if isChange { dismiss() } else { path.append(.reminders(round, number: nil)) }
                    } catch { self.error = error.localizedDescription }
                    isBusy = false
                }
            }
            .disabled(!QuizName.isPossible(draft.name))
        }
        .onAppear {
            if let name = store.named[round.id] { (isChange, draft.name) = (true, name) }
        }
    }
}

// MARK: - Registered

struct QuizRegisteredView: View {
    var round: QuizTarget
    var isEnrolled: Bool
    var isJoining: Bool
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared
    @State private var asks = false
    @State private var error: String?
    @State private var isBusy = false

    var body: some View {
        QuizPage(title: store.title(of: round.id)) {
            HeroCard {
                VStack(spacing: 6) {
                    Text(isEnrolled ? "You’re in the prize round" : "You’re enrolled").font(.title2.weight(.bold)).accessibilityAddTraits(.isHeader)
                    QuizTicking { now in
                        let left = QuizClock.seconds(until: round.startsAt, now: now)
                        let far = round.startsAt - now > 6 * 86_400_000
                        Text(isJoining ? "Starts in \(QuizClock.text(left))"
                            : "Starts in \(QuizDate.wait(until: round.startsAt, now: now)), \(QuizDate.near(round.startsAt, now: now) != nil ? QuizDate.comingShort(round.startsAt, now: now) : far ? "\(QuizDate.day(round.startsAt)) at \(QuizDate.clock(round.startsAt))" : QuizDate.short(round.startsAt))")
                            .monospacedDigit()
                            .accessibilityLabel(isJoining ? "Starts in \(QuizClock.spoken(left))" : "Starts \(QuizDate.coming(round.startsAt, now: now, inSentence: true))")
                        if isApproving { Text("Your prize place is confirmed in about a minute.").font(.subheadline.weight(.semibold)).padding(.top, 4) }
                    }
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
            }
            QuizTicking(every: 5) { _ in next }
            // A later quiz is told without its languages.
            if round.languages != nil { QuizLanguageNews(round: round) { QuizLanguageChoice(languages: round.languages).foregroundStyle(Palette.ink).card() } }
            VStack(alignment: .leading, spacing: 4) {
                Text("Enrolled as").font(.footnote).foregroundStyle(Palette.muted)
                HStack(alignment: .firstTextBaseline) {
                    Text(store.name).font(.headline).foregroundStyle(Palette.ink)
                    Spacer()
                    Button("Change name") { path.append(.rename(round)) }.font(.subheadline.weight(.semibold))
                }
                Text(store.email).font(.subheadline).foregroundStyle(Palette.ink)
            }
            .card()
            QuizReminderLine(round: round, path: $path).card()
            QuizDemoButton()
            QuizRulesLink()
            Button("Cancel or delete my enrollment") { asks = true }
                .font(.subheadline).foregroundStyle(QuizLook.red).frame(maxWidth: .infinity, minHeight: 44).disabled(isBusy)
                .confirmationDialog("Cancel or delete your enrollment?", isPresented: $asks, titleVisibility: .visible) {
                    Button("Cancel for \(QuizDate.comingDay(round.startsAt, inSentence: true))", role: .destructive) { work { try await store.cancel(round) } }
                    Button("Delete my enrollment", role: .destructive) { work { try await store.deletePlayer() } }
                    Button("Keep it", role: .cancel) {}
                } message: {
                    Text("Cancelling takes you out of this quiz and removes its reminders. You can still join and just play. Deleting also removes your name, email and answers from Daura for good.")
                }
            QuizErrorText(text: error)
        } foot: {
            if isJoining { QuizButton("Join") { store.join(round.id) } }
        }
    }

    private func work(_ action: @escaping () async throws -> Void) {
        Task {
            (isBusy, error) = (true, nil)
            do { try await action() } catch { self.error = error.localizedDescription }
            isBusy = false
        }
    }

    private var isApproving: Bool { !isEnrolled && store.isApproving(round.id) }

    private enum Mark { case done, now, later }

    private var next: some View {
        let start = QuizDate.clock(round.startsAt)
        return VStack(alignment: .leading, spacing: 0) {
            Text("What happens next").font(.headline).foregroundStyle(Palette.ink).padding(.bottom, 12).accessibilityAddTraits(.isHeader)
            line(.done, "Email confirmed", "If you win, we contact you at this address.")
            if isEnrolled {
                line(.done, "Approved for the prize round", "You can win 1st, 2nd or 3rd place.")
                line(.now, "Join \(QuizDate.comingShort(round.joinOpensAt))", "Be on time, to play every question.", isLast: true)
            } else if isApproving {
                line(.now, "Your prize place", "Confirmed in about a minute. This page shows it by itself.")
                line(.later, "Join \(QuizDate.comingShort(round.joinOpensAt))", "Be on time, to play every question.", isLast: true)
            } else {
                line(.now, "Waiting for approval", "You are not in the prize round yet. An admin approves players before \(start) \(QuizDate.comingOn(round.startsAt)). We email you when you are approved.")
                line(.later, "Join \(QuizDate.comingShort(round.joinOpensAt))", "Not approved? You still play every question and get your report card.", isLast: true)
            }
        }
        .card()
    }

    private func line(_ mark: Mark, _ title: String, _ text: String, isLast: Bool = false) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: mark == .done ? "checkmark" : mark == .now ? "clock" : "chevron.right")
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(mark == .done ? .white : mark == .now ? Palette.goldDeep : Palette.muted)
                .frame(width: 30, height: 30)
                .background { if mark == .done { Circle().fill(QuizLook.green) } else { Circle().strokeBorder(mark == .now ? Palette.gold : Palette.muted, lineWidth: 2) } }
                .accessibilityLabel(mark == .done ? "Done" : mark == .now ? "Now" : "Later")
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink)
                Text(text).font(.footnote).foregroundStyle(Palette.muted)
            }
            .fixedSize(horizontal: false, vertical: true)
            .padding(.bottom, isLast ? 0 : 16)
        }
        .background(alignment: .topLeading) { if !isLast { Rectangle().fill(Palette.line).frame(width: 2).padding(.top, 30).padding(.leading, 14) } }
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Joining with a name only

/// Also for joining late, and then for enrolled players too, who came by a reminder or a link.
struct QuizJoinView: View {
    var round: QuizTarget
    var moment: QuizMoment
    @State private var store = QuizStore.shared
    @State private var name = QuizStore.shared.name

    var body: some View {
        QuizPage(title: "Join the quiz", typing: "name") {
            HeroCard {
                if let late {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Question \(late.question) of \(late.total) is on").font(.title3.weight(.bold).monospacedDigit()).accessibilityAddTraits(.isHeader)
                        QuizProgress(question: late.question, total: late.total)
                        Text(late.total - late.question == 1 ? "Join now and play the last question." : "Join now and play the \(late.total - late.question) questions that are left.").font(.subheadline)
                    }
                    .fixedSize(horizontal: false, vertical: true)
                } else { QuizTicking { now in
                    let left = QuizClock.seconds(until: round.startsAt, now: now)
                    VStack(spacing: 2) {
                        Text("Starts in").font(.subheadline)
                        Text(QuizClock.text(left)).font(.system(.largeTitle, weight: .bold).monospacedDigit())
                    }
                    .frame(maxWidth: .infinity)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("Starts in \(QuizClock.spoken(left))")
                } }
            }
            if isRegistered {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Enrolled as").font(.footnote).foregroundStyle(Palette.muted)
                    Text(store.name).font(.headline).foregroundStyle(Palette.ink)
                    Text(store.next?.me?.enrolled == true ? "You’re in the prize round" : "You are not in the prize round this time").font(.subheadline).foregroundStyle(Palette.ink)
                }
                .card()
            } else {
                QuizNameCard(name: $name, note: "First name or nickname only. Other players see it if you are in the top three.").id("name")
            }
            QuizLanguageNews(round: round) { QuizLanguageChoice(languages: round.languages).foregroundStyle(Palette.ink).card() }
            if !isRegistered { VStack(alignment: .leading, spacing: 12) {
                Text("You’re joining just to play").font(.headline).foregroundStyle(Palette.ink)
                QuizPoint(text: late == nil ? "Every question, and your own report card" : "The questions that are left, and your own report card")
                QuizPoint(text: "You cannot win a place this time", isYes: false)
                Text("To be considered for the prize in a later quiz, enroll with your email after this one.").font(.footnote).foregroundStyle(Palette.muted)
            }
            .card() }
            Text("Your name and answers are sent to Daura.").font(.footnote).foregroundStyle(Palette.muted).padding(.horizontal, 4)
        } foot: {
            QuizButton(late == nil ? "Join now" : "Join late") { store.join(round.id, name: isRegistered ? nil : name.trimmingCharacters(in: .whitespacesAndNewlines)) }
                .disabled(!isRegistered && !QuizName.isPossible(name))
        }
    }

    private var late: (question: Int, total: Int)? { if case .late(_, _, let question, let total) = moment { (question, total) } else { nil } }
    private var isRegistered: Bool { if case .late(_, true, _, _) = moment { true } else { false } }
}
