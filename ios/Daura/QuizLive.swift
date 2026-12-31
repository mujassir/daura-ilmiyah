import Foundation
import Observation

/// What the server's messages add up to on this device. A value, so that DauraTests can play a round through it.
struct QuizPlay: Equatable {
    enum Phase: Equatable {
        /// Not let in yet.
        case joining
        /// In, and no question yet.
        case waiting
        case question
        /// Between two questions.
        case closed
        case finished
        case cancelled
        case refused(code: String, message: String)
    }

    enum Answer: Equatable { case none, sending, sent, late }

    var phase = Phase.joining
    var welcome: QuizWelcome?
    var joined = 0
    var question: QuizQuestion?
    /// The coming question, here ahead of its time. Nothing may show, speak or log it before `open`.
    private var held: QuizQuestion?
    /// The question opened by itself, and the server has not sent it yet.
    private var isAhead = false
    var closed: QuizClosed?
    /// The last tap. Another one changes it until the time is up.
    var choice: String?
    var answer = Answer.none

    var isOver: Bool {
        switch phase {
        case .finished, .cancelled, .refused: true
        default: false
        }
    }

    /// What the pause after a question is about. Never whether the answer was right: nobody here knows.
    enum Pause: Equatable { case answered, missed }

    /// In the pause between two questions: was this one answered in time?
    var pause: Pause? {
        guard closed != nil, question != nil else { return nil }
        return choice != nil && answer != .late ? .answered : .missed
    }

    /// What the pause says: its title, a line under it, and what comes.
    var pauseWords: (title: String, text: String, next: String)? {
        guard let pause, let question else { return nil }
        let isLast = question.index + 1 == question.total
        let next = isLast ? "Working out the results" : "Loading the next question"
        switch pause {
        case .answered: return ("Answer submitted", "Locked in. The right answers come at the end.", next)
        case .missed: return ("You missed this one", isLast ? "No worries. Your results are on their way." : "No worries, the quiz is still on. Get ready for the next one.", next)
        }
    }

    /// What stands under the options: how the answer stands, and in the pause what comes. Never whether it was right: nobody here knows.
    func lines(now: Int64) -> [String] {
        guard let question else { return [] }
        let state = switch answer {
        case .none: closed != nil || now >= question.closesAt ? "Time is up" : "You can change your answer until time is up."
        case .sending: "Sending…"
        case .sent: closed != nil || now >= question.closesAt ? "Answer sent" : "Answer sent. You can still change it."
        case .late: "Too late"
        }
        return closed == nil ? [state] : [state, question.index + 1 == question.total ? "Working out the results…" : "Next question"]
    }

    mutating func hear(_ message: QuizMessage) {
        switch message {
        case .welcome(let welcome):
            self.welcome = welcome
            joined = welcome.joined ?? joined
            if phase == .joining { phase = .waiting }
        case .count(let count): joined = count
        case .question(let new):
            // Back after the connection dropped in the pause: the one before the question that opened by itself.
            if let question, new.index < question.index { return }
            if new.index != question?.index { (choice, answer, closed, phase) = (nil, .none, nil, .question) } else if let question, new.closesAt > question.closesAt {
                // The server was held up: the question is open again. A tap still on its way stands, and goes on being sent.
                if answer == .late { (choice, answer) = (nil, .none) }
                (closed, phase) = (nil, .question)
            }
            // A change that is still on its way stands too: the server only has the one before.
            if let given = new.yourChoice, closed != nil || answer != .sending { (choice, answer) = (given, .sent) } else if choice != nil, answer == .sent { answer = .sending }
            (question, isAhead) = (new, false)
            if let held, held.index <= new.index { self.held = nil }
        case .next(let new):
            if new.index > question?.index ?? -1 { held = new }
        case .accepted(let index, let given):
            guard index == question?.index else { return }
            // While the question is open, another choice than the last tap is what the server had before the change: that goes on being sent.
            if closed == nil, let choice, choice != given { answer = .sending } else { (choice, answer) = (given, .sent) }
        case .late(let index):
            // Before the server's own `question` it can only have come too early: it is sent again.
            guard index == question?.index, answer != .sent, !isAhead else { return }
            answer = .late
        case .closed(let new):
            guard new.index == question?.index else { return }
            if new.yourChoice != nil { (choice, answer) = (new.yourChoice, .sent) } else if choice != nil { answer = .late }
            (closed, phase) = (new, .closed)
        case .finished: phase = .finished
        case .cancelled: phase = .cancelled
        case .error(let code, let message): phase = .refused(code: code, message: message)
        }
    }

    /// When the coming question opens, if it is here already.
    var opensNext: Int64? { isOver ? nil : held?.opensAt }

    /// Shows the coming question if its time has come.
    mutating func open(now: Int64) {
        guard !isOver, let held, now >= held.opensAt else { return }
        (question, self.held, isAhead) = (held, nil, true)
        (choice, answer, closed, phase) = (nil, .none, nil, .question)
    }

    /// Whether the tap counts and is to be sent. Until the time is up it can be another one than before.
    mutating func tap(_ option: String, now: Int64) -> Bool {
        guard phase == .question, let question, choice != option, answer != .late, now < question.closesAt,
              question.options.contains(where: { $0.id == option }) else { return false }
        (choice, answer) = (option, .sending)
        return true
    }

    /// Something should have come by now, so the connection may be dead without saying so.
    func isOverdue(now: Int64) -> Bool {
        switch phase {
        case .waiting: welcome.map { now > $0.opensAt + 3000 } ?? false
        case .question: question.map { now > $0.closesAt + 4000 } ?? false
        case .closed: closed.map { now > $0.until + 3000 } ?? false
        default: false
        }
    }
}

/// The live connection of one round: it joins, answers, and comes back by itself when the connection drops.
@MainActor @Observable
final class QuizLive {
    enum Entry: Equatable { case key(String), token(String), name(String) }

    private(set) var round: String?
    private(set) var play = QuizPlay()
    private(set) var isConnected = false
    /// For the screen: gone longer than a moment.
    private(set) var isLost = false

    /// The server let this device in, with the key to come back.
    @ObservationIgnored var onWelcome: ((String, QuizWelcome) -> Void)?
    /// The server's time in a message, and when it came.
    @ObservationIgnored var onTime: ((Int64, Int64) -> Void)?
    /// How long a `ping` and its `pong` took.
    @ObservationIgnored var onTrip: ((Int64) -> Void)?
    /// The key is no longer known.
    @ObservationIgnored var onBadKey: ((String) -> Void)?
    @ObservationIgnored var now: () -> Int64 = { 0 }

    @ObservationIgnored private var entry: Entry?
    @ObservationIgnored private var fallback: Entry?
    @ObservationIgnored private var device = ""
    @ObservationIgnored private var socket: URLSessionWebSocketTask?
    /// Goes up with each connection, so that an old one is not listened to any more.
    @ObservationIgnored private var turn = 0
    @ObservationIgnored private var failures = 0
    @ObservationIgnored private var opened: Int64 = 0
    @ObservationIgnored private var heard: Int64 = 0
    @ObservationIgnored private var asked: Int64?
    @ObservationIgnored private var pinged: Int64?
    @ObservationIgnored private var opening: Task<Void, Never>?
    @ObservationIgnored private var sent: Int64 = 0
    @ObservationIgnored private var tapped: Int64 = 0
    @ObservationIgnored private var lostAt: Int64?
    @ObservationIgnored private var watch: Task<Void, Never>?
    @ObservationIgnored private var retry: Task<Void, Never>?

    private static let session: URLSession = {
        let settings = URLSessionConfiguration.ephemeral
        settings.timeoutIntervalForRequest = 60 // the pings notice a dead connection much sooner
        return URLSession(configuration: settings)
    }()

    var isOn: Bool { round != nil && !play.isOver }

    /// `fallback`: for when the key is no longer known.
    func join(_ round: String, as entry: Entry, fallback: Entry? = nil, device: String) {
        leave()
        (self.round, self.entry, self.fallback, self.device) = (round, entry, fallback, device)
        play = QuizPlay()
        failures = 0
        connect()
        watch = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(0.5))
                self?.look()
            }
        }
    }

    /// Closes the connection. The server goes on, and the key opens it again.
    func leave() {
        turn += 1
        watch?.cancel()
        retry?.cancel()
        opening?.cancel()
        socket?.cancel(with: .normalClosure, reason: nil)
        (socket, round, isConnected, isLost, lostAt) = (nil, nil, false, false, nil)
    }

    func tap(_ option: String) {
        guard play.tap(option, now: now()) else { return }
        tapped = QuizClock.ticks()
        sendAnswer()
    }

    /// The app was away; iOS closes its connections then, often without a word.
    func cameBack() {
        guard isOn, QuizClock.ticks() - heard > 2000 else { return }
        failures = 0
        reconnect()
    }

    private func connect() {
        guard let round, let entry, let url = QuizAPI.play(round: round) else { return }
        turn += 1
        let mine = turn
        socket?.cancel(with: .goingAway, reason: nil)
        let socket = Self.session.webSocketTask(with: url)
        self.socket = socket
        (opened, heard, asked, pinged) = (QuizClock.ticks(), QuizClock.ticks(), nil, nil)
        socket.resume()
        var join: [String: Any] = ["type": "join", "device": device, "platform": "ios"]
        switch entry {
        case .key(let key): join["key"] = key
        case .token(let token): join["token"] = token
        case .name(let name): join["name"] = name
        }
        send(join)
        Task { [weak self] in
            while true {
                do {
                    let message = try await socket.receive()
                    let received = QuizClock.ticks()
                    guard let self, self.turn == mine else { return }
                    self.heard = received
                    self.asked = nil
                    guard case .string(let text) = message else { continue }
                    if text == "pong", let pinged = self.pinged {
                        self.onTrip?(received - pinged)
                        self.pinged = nil
                    }
                    guard let (said, time) = QuizMessage.read(text) else { continue }
                    if let time { self.onTime?(time, received) }
                    self.hear(said)
                } catch {
                    guard let self, self.turn == mine else { return }
                    self.reconnect()
                    return
                }
            }
        }
    }

    private func hear(_ message: QuizMessage) {
        guard let round else { return }
        if case .error(let code, _) = message, case .key = entry, code == "unknown_player" {
            onBadKey?(round)
            if let fallback, play.welcome == nil {
                (entry, self.fallback) = (fallback, nil)
                return connect()
            }
        }
        if case .welcome(let welcome) = message {
            (isConnected, isLost, lostAt, failures) = (true, false, nil, 0)
            entry = .key(welcome.key)
            onWelcome?(round, welcome)
        }
        play.hear(message)
        switch message {
        case .welcome:
            // The tap did not reach the server before the connection dropped.
            if play.answer == .sending, play.closed == nil { sendAnswer() }
            ping()
        case .question: if play.answer == .sending, play.closed == nil, QuizClock.ticks() - sent > 1000 { sendAnswer() }
        case .closed: ping()
        case .accepted, .late: if play.answer == .sending { tapped = QuizClock.ticks() } // refused as too early, or about an earlier tap, but the connection is alive
        case .next: openInTime()
        default: break
        }
        if play.isOver { stop() }
    }

    /// Shows the question that came ahead when the server's time says so, also while the connection is gone.
    private func openInTime() {
        opening?.cancel()
        opening = Task { [weak self] in
            while !Task.isCancelled, let self, let time = self.play.opensNext {
                let wait = time - self.now()
                if wait <= 0 { return self.play.open(now: self.now()) }
                // In short steps: what is known of the server's time can still get better.
                try? await Task.sleep(for: .milliseconds(min(wait, 100)), tolerance: .zero)
            }
        }
    }

    /// Asks for a `pong`, to know how long the way takes.
    private func ping() {
        guard pinged == nil else { return }
        pinged = QuizClock.ticks()
        socket?.send(.string("ping")) { _ in }
    }

    private func stop() {
        turn += 1
        watch?.cancel()
        retry?.cancel()
        opening?.cancel()
        socket?.cancel(with: .normalClosure, reason: nil)
        (socket, isConnected, isLost) = (nil, false, false)
    }

    private func reconnect() {
        guard isOn else { return }
        turn += 1
        socket?.cancel(with: .goingAway, reason: nil)
        socket = nil
        isConnected = false
        lostAt = lostAt ?? QuizClock.ticks()
        // A little apart, or every phone would come back at the same moment.
        let wait = failures == 0 ? Double.random(in: 0...0.3) : min(4, 0.5 * pow(2, Double(failures - 1))) + .random(in: 0...0.5)
        failures += 1
        retry?.cancel()
        retry = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait))
            if !Task.isCancelled { self?.connect() }
        }
    }

    /// Twice a second: is the connection still alive?
    private func look() {
        guard isOn else { return }
        let ticks = QuizClock.ticks()
        isLost = lostAt.map { ticks - $0 > 1200 } ?? (play.phase == .joining && ticks - opened > 3000)
        guard socket != nil else { return }
        let age = ticks - opened
        // Connecting goes there and back several times: on a slow connection that alone is seconds.
        if !isConnected { if age > 12_000 { reconnect() }; return }
        if let asked { if ticks - asked > 6000 { return reconnect() } } else if ticks - heard > 10_000 {
            asked = ticks
            pinged = nil
            ping()
        }
        // No word about the answer: the same one again, until the question closes. The server counts it once.
        if play.answer == .sending, play.closed == nil {
            if ticks - tapped > 5000, age > 5000 { return reconnect() }
            if ticks - sent > 1500 { sendAnswer() }
        }
        if play.isOverdue(now: now()), age > 5000 { reconnect() }
    }

    private func sendAnswer() {
        guard let question = play.question, let choice = play.choice else { return }
        sent = QuizClock.ticks()
        guard isConnected else { return } // sent with the question that comes after the reconnect
        send(["type": "answer", "index": question.index, "choice": choice])
    }

    private func send(_ message: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: message) else { return }
        // A failure shows in `receive` too, which reconnects.
        socket?.send(.string(String(decoding: data, as: UTF8.self))) { _ in }
    }
}
