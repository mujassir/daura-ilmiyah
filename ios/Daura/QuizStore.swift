import Foundation
import Observation
import UserNotifications

/// The quiz on this device: the next round, the player, the reminders and the live connection.
@MainActor @Observable
final class QuizStore {
    static let shared = QuizStore()

    private(set) var next: QuizNext?
    private(set) var memory = QuizMemory()
    private(set) var clock = QuizClock()
    let live = QuizLive()
    private(set) var history = QuizHistory() {
        didSet { if history != oldValue { keep(history, "quiz.history") } }
    }
    private let resultFiles = QuizResultFiles()
    /// Kept on this device, so that they open without a connection.
    private(set) var certificates = QuizCertificateShelf() {
        didSet { if certificates != oldValue { keep(certificates, "quiz.certificates") } }
    }
    /// The quiz covers the app.
    var isShown = false
    /// Goes up when a reminder or a daura://quiz link asks for the quiz.
    var asked = 0
    /// What the quiz opens with, when it was not the card's own button.
    @ObservationIgnored var askedResults: String?
    @ObservationIgnored var askedRegister: QuizTarget?
    @ObservationIgnored var asksHistory = false
    /// Quizzes whose invitation was put away on this device.
    private(set) var declined = UserDefaults.standard.stringArray(forKey: "quiz.declined") ?? []
    /// Registered before this app could tell so.
    @ObservationIgnored private var untold: QuizTarget?
    @ObservationIgnored private var approval: (time: Int64, task: Task<Void, Never>)?
    /// The last name and confirmed email used, to fill in.
    private(set) var name = UserDefaults.standard.string(forKey: "quiz.name") ?? ""
    private(set) var email = UserDefaults.standard.string(forKey: "quiz.email") ?? ""
    /// The quizzes someone enrolled for with a name only, and that name, by id.
    private(set) var named = UserDefaults.standard.dictionary(forKey: "quiz.named") as? [String: String] ?? [:]
    /// What the server still has to hear of them, by id: the name, or nothing for one that was deleted.
    @ObservationIgnored private var unsent = UserDefaults.standard.dictionary(forKey: "quiz.named.unsent") as? [String: String] ?? [:] {
        didSet { UserDefaults.standard.set(unsent, forKey: "quiz.named.unsent") }
    }
    @ObservationIgnored private var sending: Task<Void, Never>?

    /// The last one made, for the next quiz.
    private(set) var choice: QuizReminderChoice
    /// The quizzes to be reminded of, by id.
    private(set) var reminded: [String: QuizReminderChoice]
    /// iOS does not allow this app's notifications.
    private(set) var areNotificationsOff = false
    /// How often in a row iOS refused to save a quiz's reminders, though notifications are allowed. By id; not there when they are saved.
    private(set) var refused: [String: Int] = [:]
    /// Rounds put into the calendar from here.
    private(set) var calendar: String?

    @ObservationIgnored private var secrets: QuizSecrets
    @ObservationIgnored private var fetched: Int64?
    @ObservationIgnored private var tried: Int64?
    @ObservationIgnored private var isAsking = false
    /// The server's time less the device's, for before the server answers.
    @ObservationIgnored private var skew = Int64(UserDefaults.standard.integer(forKey: "quiz.skew"))

    /// One for this app on this device, made for the quiz only.
    @ObservationIgnored let device: String = {
        if let saved = UserDefaults.standard.string(forKey: "quiz.device") { return saved }
        let new = UUID().uuidString.lowercased()
        UserDefaults.standard.set(new, forKey: "quiz.device")
        return new
    }()

    /// The app has one, `shared`; the tests make their own, which read what is saved, but not whose email was confirmed on this device: they give their own `secrets`.
    init(secrets own: QuizSecrets = .load()) {
        secrets = own
        let defaults = UserDefaults.standard
        func saved<T: Decodable>(_ key: String) -> T? { defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) } }
        next = saved("quiz.next")
        choice = saved("quiz.reminders") ?? QuizReminderChoice()
        reminded = saved("quiz.reminded") ?? [:]
        calendar = defaults.string(forKey: "quiz.calendar")
        history = saved("quiz.history") ?? QuizHistory()
        certificates = saved("quiz.certificates") ?? QuizCertificateShelf()
        memory.seen = defaults.string(forKey: "quiz.seen")
        memory.joined = Set(secrets.rounds.map(\.id))
        live.now = { [unowned self] in now }
        live.onTime = { [unowned self] in clock.hear($0, received: $1) }
        live.onTrip = { [unowned self] in clock.hear(trip: $0) }
        live.onWelcome = { [unowned self] round, welcome in
            secrets.set(welcome.key, for: round)
            keepSecrets()
        }
        live.onBadKey = { [unowned self] round in
            secrets.set(nil, for: round)
            keepSecrets()
        }
    }

    /// Children do not take part: not in their profiles, nor on their own devices.
    var isAllowed: Bool { !Family.isChildDevice && QuizAPI.base != nil }

    var now: Int64 { clock.now() ?? Int64(Date().timeIntervalSince1970 * 1000) + skew }

    var moment: QuizMoment {
        guard isAllowed else { return .hidden }
        var memory = memory
        if live.isOn, let question = live.play.question { memory.question = question.index + 1 }
        return QuizMoment.at(now, next: next, memory: memory)
    }

    /// The invitation on the card, until it is put away.
    var invitation: QuizTarget? {
        guard isAllowed, let round = next?.invitation(now), !declined.contains(round.id) else { return nil }
        return round
    }

    func decline(_ round: QuizTarget) {
        declined = declined.suffix(9) + [round.id]
        UserDefaults.standard.set(declined, forKey: "quiz.declined")
    }

    /// Registered, and the prize place comes within a minute or so.
    func isApproving(_ round: String) -> Bool { next?.isApproving(round, now: now) ?? false }

    /// The language chosen in the quiz; until then, that of Learn Salah.
    private(set) var wish = UserDefaults.standard.string(forKey: "quiz.language").flatMap(SalahLanguage.init)

    /// The language to show a round in, of those allowed in it.
    func language(_ allowed: [String]?) -> SalahLanguage {
        QuizLanguages.pick(quiz: wish, learn: UserDefaults.standard.string(forKey: SalahLanguage.storageKey).flatMap(SalahLanguage.init),
                           isPhoneUrdu: Locale.preferredLanguages.first?.hasPrefix("ur") ?? false, from: QuizLanguages.read(allowed))
    }

    /// Said once for a round that does not allow the language chosen earlier. The choice is kept for later rounds.
    func languageNews(_ round: QuizTarget) -> String? {
        guard let wish, !QuizLanguages.read(round.languages).contains(wish), UserDefaults.standard.string(forKey: "quiz.languageTold") != round.id else { return nil }
        UserDefaults.standard.set(round.id, forKey: "quiz.languageTold")
        return "This quiz is in \(QuizLanguages.name(language(round.languages)))."
    }

    func choose(_ language: SalahLanguage) {
        wish = language
        UserDefaults.standard.set(language.rawValue, forKey: "quiz.language")
    }

    var title: String { next?.title ?? "Daura Live Quiz" }
    /// While one quiz runs, a page can be about a later one with its own name.
    func title(of round: String) -> String { next?.me?.rounds?.first { $0.id == round }?.title ?? title }

    /// The server has answered since the app came to the front, or could not be reached. Until then what is known may be a week old.
    var hasAsked: Bool { fetched != nil || (tried != nil && !isAsking) }

    /// Counts the reminders and links tapped while the quiz is already open.
    private(set) var turns = 0
    func openAgain() { turns += 1 }
    var hasToken: Bool { secrets.token != nil }
    private var api: QuizAPI { QuizAPI(token: secrets.token) }

    // MARK: Keeping up with the server

    /// Runs while the card or the quiz is on the screen.
    func follow() async {
        while !Task.isCancelled {
            if isDue { await refresh() }
            try? await Task.sleep(for: .seconds(1))
        }
    }

    /// The app came to the front.
    func cameBack() {
        guard !Family.isPairedDevice else { Task { await stopReminders() }; return }
        (fetched, tried) = (nil, nil)
        live.cameBack()
        // Without the card on the screen it is asked only if there are reminders that may have to move.
        if !reminded.isEmpty { Task { await refresh() } }
    }

    private var isDue: Bool {
        guard isAllowed, !live.isOn else { return false }
        let ticks = QuizClock.ticks()
        // After a failure not at once again.
        if let tried, ticks - tried < (isWaitedFor ? 10_000 : 60_000), fetched.map({ $0 < tried }) ?? true { return false }
        guard let fetched, let offset = clock.offset else { return true }
        // Reminders that iOS refused are tried once more soon, and after that each time the server is asked.
        if refused.values.contains(1), ticks - fetched > 10_000 { return true }
        let age = ticks - fetched
        // A little after the change, and not every phone at once.
        if let change = QuizMoment.change(after: fetched + offset, next: next), now > change + spread { return true }
        switch moment {
        case .joining: return age > 15_000
        case .playing, .late, .missed: return age > 60_000
        case .finished(let results, _): return age > (next?.round?.id == results ? 15_000 : 600_000)
        default: return age > 600_000
        }
    }

    /// The Learn tab alone, with no quiz near, can wait longer for a server or a connection that is away.
    private var isWaitedFor: Bool {
        guard !isShown else { return true }
        switch moment {
        case .joining, .playing, .late, .missed, .finished: return true
        default: return false
        }
    }

    @ObservationIgnored private let spread = Int64.random(in: 200...2000)

    func refresh() async {
        guard !isAsking, QuizAPI.base != nil, !Family.isPairedDevice else { return }
        isAsking = true
        defer { isAsking = false }
        let token = secrets.token, sent = QuizClock.ticks()
        tried = sent
        guard let new = try? await api.next() else { return }
        let received = QuizClock.ticks()
        // Registered or signed out meanwhile: what came is about the player of before.
        guard token == secrets.token else { return }
        fetched = received
        if !live.isOn { clock.set(new.serverTime, sent: sent, received: received) }
        skew = now - Int64(Date().timeIntervalSince1970 * 1000)
        UserDefaults.standard.set(Int(skew), forKey: "quiz.skew")
        // Results from before this device knew of the quiz are no news to it.
        if next == nil, memory.seen == nil, let last = QuizMoment.last(now, new) { saw(results: last.id) }
        let old = next
        next = new
        keep(new, "quiz.next")
        await tellEnrolled(since: old)
        followApproval()
        let current = QuizReminder.updated(reminded, by: new)
        if current != reminded { keepReminded(current) }
        if let me = new.me { remember(me) } else if token != nil { forgetToken() }
        await planReminders()
        await sendUnsent()
    }

    private func keep<T: Encodable>(_ value: T, _ key: String) { UserDefaults.standard.set(try? JSONEncoder().encode(value), forKey: key) }

    private func remember(_ me: QuizNext.Me) {
        remember(name: me.name)
        guard let new = me.email else { return }
        email = new
        UserDefaults.standard.set(new, forKey: "quiz.email")
    }

    private func remember(name new: String) {
        name = new
        UserDefaults.standard.set(new, forKey: "quiz.name")
    }

    /// Enrolls with a name only, to just play. Fails only for a name the server refuses; without a connection it hears of it later.
    func enroll(name: String, for round: QuizTarget) async throws {
        await sending?.value
        let before = unsent.removeValue(forKey: round.id)
        do { try await QuizAPI().named(round: round.id, name: name, device: device) } catch let error as QuizError {
            if error.code == "bad_name" { unsent[round.id] = before; throw error }
            if error.isPassing { unsent[round.id] = name }
        } catch { unsent[round.id] = name }
        remember(name: name)
        // Those of quizzes that are over are not kept.
        let current = [next?.round?.id, next?.following?.id]
        named = named.filter { current.contains($0.key) }
        named[round.id] = name
        UserDefaults.standard.set(named, forKey: "quiz.named")
    }

    /// Takes back an enrollment with a name only, and its reminders.
    func deleteNameOnly(for round: String) async {
        let current = [next?.round?.id, next?.following?.id]
        named = named.filter { $0.key != round && current.contains($0.key) }
        UserDefaults.standard.set(named, forKey: "quiz.named")
        // The name stays only where it is also that of a confirmed email, or of the other quiz.
        if !hasToken, named.isEmpty { remember(name: "") }
        await stopReminders(for: round)
        unsent[round] = ""
        await sendUnsent()
    }

    /// One after the other, so that an earlier word never arrives after a later one.
    private func sendUnsent() async {
        guard !unsent.isEmpty else { return }
        let before = sending
        let task = Task {
            await before?.value
            for (round, name) in unsent {
                do { try await QuizAPI().named(round: round, name: name.isEmpty ? nil : name, device: device) } catch {
                    if (error as? QuizError)?.isPassing ?? true { continue }
                }
                if unsent[round] == name { unsent[round] = nil }
            }
        }
        sending = task
        await task.value
    }

    private func keepSecrets() {
        memory.joined = Set(secrets.rounds.map(\.id))
        secrets.save()
    }

    private func forgetToken() {
        secrets.token = nil
        next?.me = nil
        keepSecrets()
        // The registrations are gone, and their reminders with them.
        keepReminded(reminded.filter { $0.value.play != nil })
        Task { await planReminders() }
    }

    // MARK: The player

    func sendCode(email: String) async throws { try await api.sendCode(email: email, device: device) }

    /// With `code` for a new email; without, for the one confirmed on this device before.
    func register(_ round: QuizTarget, name: String, email: String? = nil, code: String? = nil) async throws {
        let wasRegistered = next?.isRegistered(for: round.id) ?? false
        do {
            // A code makes a player of its own; an old token must not speak for another email.
            let api = code == nil ? api : QuizAPI()
            let done = try await api.register(round: round.id, name: name, email: email, code: code, device: device)
            if let token = done.token { secrets.token = token }
            keepSecrets()
            apply(done.me)
            if let email { self.email = email; UserDefaults.standard.set(email, forKey: "quiz.email") }
            followApproval()
            if !wasRegistered || code != nil {
                untold = round
                await tellRegistered()
                await planReminders()
            }
            // Reminders were chosen for an earlier round: the same ones for this.
            if reminded[round.id] == nil, UserDefaults.standard.data(forKey: "quiz.reminders") != nil { await setReminders(choice, for: round) }
        } catch let error as QuizError {
            if error.code == "unauthorized" { forgetToken() }
            if ["closed", "full", "already_registered"].contains(error.code) { Task { await refresh() } }
            throw error
        }
    }

    func cancel(_ round: QuizTarget) async throws {
        apply(try await api.cancel(round: round.id).me)
        await stopReminders(for: round.id)
    }

    func deletePlayer() async throws {
        do { try await api.deletePlayer() } catch let error as QuizError where error.code == "unauthorized" {} // gone already
        secrets = QuizSecrets()
        keepSecrets()
        certificates.removeOfEmail()
        history.removeOfEmail().forEach(resultFiles.remove)
        next?.me = nil
        for round in named.keys { unsent[round] = "" }
        (name, email, named) = ("", "", [:])
        for key in ["quiz.name", "quiz.email", "quiz.named"] { UserDefaults.standard.removeObject(forKey: key) }
        await stopReminders()
        await sendUnsent()
    }

    private func apply(_ me: QuizNext.Me?) {
        guard let me else { return }
        next?.me = me
        if let next { keep(next, "quiz.next") }
        remember(me)
    }

    // MARK: The live round

    /// As the registered player, or with a name only.
    func join(_ round: String, name: String? = nil) {
        if let name { remember(name: name) }
        let fresh: QuizLive.Entry? = name.map { .name($0) } ?? (next?.me?.registered == true ? secrets.token.map { .token($0) } : nil)
        let key = secrets.key(round).map(QuizLive.Entry.key)
        guard let entry = key ?? fresh else { return }
        live.join(round, as: entry, fallback: key == nil ? nil : fresh, device: device)
    }

    func hasKey(_ round: String) -> Bool { secrets.key(round) != nil }

    func leave() {
        live.leave()
        fetched = nil // the card shows at once where the round is
    }

    // MARK: Certificates

    func sendCertificateCode(email: String) async throws { try await QuizAPI().sendCertificateCode(email: email, device: device) }

    func signIn(email: String, code: String) async throws {
        let done = try await QuizAPI().signIn(email: email, code: code)
        secrets.token = done.token
        keepSecrets()
        remember(name: done.name)
        self.email = done.email
        UserDefaults.standard.set(done.email, forKey: "quiz.email")
        await refreshHistory()
        await refresh()
    }

    /// The quizzes of the confirmed email, and those played on this device with a name only, with their certificates.
    func refreshHistory() async {
        guard isAllowed else { return }
        if let token = secrets.token, let list = try? await api.quizzes().quizzes, token == secrets.token { history.set(ofEmail: list) }
        // Played before this list was there, or never looked at.
        for round in secrets.rounds.map(\.id) where !history.has(round) { _ = try? await results(round) }
        // While the server still has the answers.
        for quiz in history.all where now - quiz.startsAt < 30 * 86_400_000 && !resultFiles.has(quiz.roundId) { _ = try? await results(quiz.roundId) }
        await refreshCertificates()
    }

    /// Those of the confirmed email, and of the quizzes this device played with a name only. Without a connection the kept ones stay.
    func refreshCertificates() async {
        guard isAllowed else { return }
        if let token = secrets.token, let list = try? await api.certificates().certificates, token == secrets.token { certificates.set(ofEmail: list) }
        for round in certificates.kept.filter({ !$0.isOfEmail && (!$0.certificate.isReady || !$0.certificate.nameFixed || $0.certificate.kind == .quiz) }).map(\.certificate.roundId) {
            guard let key = secrets.key(round), let results = try? await QuizAPI().results(round: round, key: key) else { continue }
            certificates.set(results.certificate, for: round, isOfEmail: false)
        }
    }

    func confirm(name: String, onCertificateOf round: String) async throws {
        let isOfEmail = certificates.kept.first { $0.certificate.roundId == round }?.isOfEmail ?? hasToken
        do {
            let done = try await api.nameCertificate(round: round, name: name, key: isOfEmail ? nil : secrets.key(round))
            certificates.set(done.certificate, for: round, isOfEmail: isOfEmail)
        } catch let error as QuizError {
            // An admin was faster: show what it says now.
            if error.code == "fixed" { await refreshCertificates() }
            throw error
        }
    }

    func results(_ round: String) async throws -> QuizResults {
        let kept = resultFiles.read(round)
        var results: QuizResults
        // Without a connection, or once the server has deleted this player's part, the kept ones are shown.
        do { results = try await askResults(round) } catch {
            guard let kept, (error as? QuizError)?.code != "not_ready" else { throw error }
            return kept
        }
        // The server deletes the answers after 30 days.
        if results.review.isEmpty, let kept { results.review = kept.review }
        if let played = QuizPlayed(results) {
            history.set(played, isOfEmail: hasToken && results.me?.registered == true)
            resultFiles.write(results)
        }
        // Of the email if this player has one here, whichever key was asked with.
        certificates.set(results.certificate, for: round, isOfEmail: hasToken && results.me?.registered == true)
        return results
    }

    private func askResults(_ round: String) async throws -> QuizResults {
        // A registered player has a token too, but only the key is there for everyone who joined.
        do {
            do { return try await api.results(round: round, key: secrets.key(round)) } catch let error as QuizError {
                guard case .server(401, _, _) = error, secrets.key(round) != nil else { throw error }
                return try await api.results(round: round, key: nil)
            }
        } catch let error as QuizError {
            // Neither is known any more, for example after the player was deleted: the card does not offer these results again.
            if case .server(401, _, _) = error {
                secrets.set(nil, for: round)
                forgetToken()
            }
            throw error
        }
    }

    func hasSeen(results round: String) -> Bool { memory.seen == round }

    func saw(results round: String) {
        memory.seen = round
        UserDefaults.standard.set(round, forKey: "quiz.seen")
    }

    func report(_ name: String, round: String) async throws { try await api.report(round: round, name: name, device: device) }

    // MARK: Reminders

    /// Those still to come for this round, if they are set.
    func reminders(for round: QuizTarget) -> [QuizReminder] {
        reminded[round.id].map { QuizReminder.plan($0, for: round, title: title, now: now) } ?? []
    }

    func setReminders(_ new: QuizReminderChoice, for round: QuizTarget) async {
        var new = new
        new.play = nil // of this quiz, below
        choice = new
        keep(new, "quiz.reminders")
        guard new.hour || new.tenMinutes || new.joining else { return await stopReminders(for: round.id) }
        // Those of quizzes long over are not kept for ever.
        var kept = reminded.count > 9 ? reminded.filter { id, choice in (choice.play?.startsAt ?? 0) > now || next?.me?.rounds?.contains { $0.id == id } ?? false } : reminded
        kept[round.id] = new
        let isRegistered = next?.me?.rounds?.contains { $0.id == round.id } ?? (next?.me?.registered == true)
        if !isRegistered { kept[round.id]?.play = .init(title: title, startsAt: round.startsAt, joinOpensAt: round.joinOpensAt) }
        keepReminded(kept)
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        await checkNotifications()
        await tellRegistered()
        await planReminders()
    }

    /// iOS asks once and never again, whatever the answer.
    func allowNotifications() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        await checkNotifications()
        await tellRegistered()
        await planReminders()
    }

    /// Says that the player is registered, once iOS allows it: someone new is asked only after registering.
    private func tellRegistered() async {
        guard let round = untold, let next, next.isRegistered(for: round.id) else { return untold = nil }
        guard await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .authorized, untold == round else { return }
        untold = nil
        if let news = QuizNews.enrolling(round, title: title(of: round.id), in: next) { await tell(news) }
    }

    /// The prize place that was on its way is there: this takes the place of what was planned to tell of it.
    private func tellEnrolled(since old: QuizNext?) async {
        guard let old, let next else { return }
        let quizzes = (next.me?.rounds ?? []).map { ($0.id, $0.startsAt) } + (next.round.map { [($0.id, $0.startsAt)] } ?? [])
        for id in Set(quizzes.map(\.0)) where next.isEnrolled(in: id) {
            // Later, the planned one has come already, and one is enough.
            guard let due = old.approval(of: id), now < due + QuizNews.wait else { continue }
            UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [QuizNews.approvalID(id)])
            guard let start = quizzes.first(where: { $0.0 == id })?.1, start > now else { continue }
            await tell(.enrolled(id, title: title(of: id), startsAt: start))
        }
    }

    private func tell(_ news: QuizNews) async { try? await UNUserNotificationCenter.current().add(news.request(skew: skew)) }

    /// Asks the server just after the prize place is due, and once more if it is not there yet.
    private func followApproval() {
        let time = next?.round.flatMap { next?.approval(of: $0.id) }.flatMap { now < $0 + 12_000 ? $0 : nil }
        guard time != approval?.time else { return }
        // Its own second question goes on, though the time is no longer told.
        if time == nil, let approval, now < approval.time + 13_000, next?.me?.registered == true, next?.me?.enrolled == false { return }
        approval?.task.cancel()
        approval = time.map { time in
            (time, Task { [weak self] in
                for wait: Int64 in [2000, 12_000] {
                    guard let self else { return }
                    try? await Task.sleep(for: .milliseconds(max(0, time + wait - self.now)))
                    guard !Task.isCancelled, let next = self.next, next.me?.registered == true, next.me?.enrolled == false else { return }
                    // It must not end with the question it asks.
                    await Task { await self.refresh() }.value
                }
            })
        }
    }

    func checkNotifications() async {
        let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        areNotificationsOff = status == .denied
    }

    func addedToCalendar(_ round: QuizTarget) {
        calendar = round.id
        UserDefaults.standard.set(round.id, forKey: "quiz.calendar")
    }

    /// For one quiz, or for all.
    func stopReminders(for round: String? = nil) async {
        keepReminded(round.map { id in reminded.filter { $0.key != id } } ?? [:])
        await planReminders()
    }

    private func keepReminded(_ rounds: [String: QuizReminderChoice]) {
        reminded = rounds
        keep(rounds, "quiz.reminded")
    }

    /// Makes what waits in iOS the same as what is chosen here for the quizzes as the server has them now.
    private func planReminders() async {
        // Without a word from the server nothing changes, unless they were taken back here.
        guard next != nil || reminded.isEmpty else { return }
        let plan = next.map { QuizReminder.plan(reminded, in: $0, now: now) } ?? []
        let untold = next.map { QuizReminder.untold(reminded, in: $0) } ?? []
        let news = next.map { QuizNews.plan($0, now: now) } ?? []
        let center = UNUserNotificationCenter.current(), ids = Set(plan.map(\.id) + news.map(\.id))
        let old = await center.pendingNotificationRequests().map(\.identifier).filter { id in
            id.hasPrefix(QuizReminder.prefix) && !ids.contains(id) && !untold.contains { id.hasSuffix($0) }
        }
        if !old.isEmpty { center.removePendingNotificationRequests(withIdentifiers: old) }
        let failed = await QuizReminder.save(plan, to: center, skew: skew)
        // With notifications off, that is what the page tells.
        if !failed.isEmpty { await checkNotifications() }
        refused = areNotificationsOff ? [:] : QuizReminder.refusals(refused, after: failed)
        for one in news { await tell(one) }
    }
}

/// What saves notifications: iOS, or a stand-in for the tests.
@MainActor
protocol QuizNotifying {
    func add(_ request: UNNotificationRequest) async throws
}
extension UNUserNotificationCenter: QuizNotifying {}

extension QuizReminder {
    /// The quizzes with a reminder that was refused.
    @MainActor static func save(_ plan: [QuizReminder], to center: some QuizNotifying, skew: Int64 = 0) async -> Set<String> {
        var failed: Set<String> = []
        for reminder in plan { do { try await center.add(reminder.request(skew: skew)) } catch { failed.insert(reminder.round) } }
        return failed
    }

    /// Counts on for those refused again, and forgets those that are saved now.
    static func refusals(_ old: [String: Int], after failed: Set<String>) -> [String: Int] {
        Dictionary(uniqueKeysWithValues: failed.map { ($0, old[$0, default: 0] + 1) })
    }

    /// `skew`: how far the server's clock is ahead of this device's, which iOS goes by.
    func request(skew: Int64 = 0) -> UNNotificationRequest { .quiz(id, title: title, body: body, sound: sound, at: time, skew: skew) }
}

extension QuizNews {
    func request(skew: Int64 = 0) -> UNNotificationRequest { .quiz(id, title: title, body: body, sound: true, at: time, skew: skew) }
}

private extension UNNotificationRequest {
    /// Without a time it comes at once.
    static func quiz(_ id: String, title: String, body: String, sound: Bool, at time: Int64?, skew: Int64) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = sound ? .default : nil
        content.userInfo = ["kind": "quiz"]
        guard let time else { return UNNotificationRequest(identifier: id, content: content, trigger: nil) }
        // In UTC, so that it stays the same moment for someone who travels.
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        var parts = calendar.dateComponents([.year, .month, .day, .hour, .minute, .second], from: QuizDate.date(time - (abs(skew) > 2000 ? skew : 0)))
        parts.calendar = calendar
        parts.timeZone = .gmt
        // The same id takes the place of the earlier one.
        return UNNotificationRequest(identifier: id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: parts, repeats: false))
    }
}
