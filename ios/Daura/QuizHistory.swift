import SwiftUI

// The quizzes someone took part in, with the results and the certificate of each.

/// One of `GET /v1/quizzes`, or a quiz played on this device.
struct QuizPlayed: Codable, Equatable, Identifiable {
    var roundId: String
    var title: String
    var startsAt: Int64
    var points: Int
    var right: Int
    var total: Int
    var place: Int?
    var id: String { roundId }

    /// 18 of 25 right · 2nd place
    var score: String { ["\(right) of \(total) right", place.flatMap { points > 0 ? "\(quizOrdinal($0)) place" : nil }].compactMap { $0 }.joined(separator: " · ") }
}

extension QuizPlayed {
    /// Nothing for someone who did not play.
    init?(_ results: QuizResults) {
        guard let me = results.me else { return nil }
        self.init(roundId: results.roundId, title: results.title, startsAt: results.startsAt, points: me.points, right: me.right, total: me.total, place: me.place)
    }
}

/// The quiz to show first: the last one whose results may be seen, or the last one played. No score for someone who did not play it.
struct QuizLatest: Equatable {
    var roundId: String
    var startsAt: Int64
    var score: String?

    static func of(last: (id: String, startsAt: Int64)?, played: [QuizPlayed]) -> QuizLatest? {
        let mine = last.flatMap { last in played.first { $0.roundId == last.id } } ?? played.first.flatMap { $0.startsAt > last?.startsAt ?? 0 ? $0 : nil }
        if let mine { return QuizLatest(roundId: mine.roundId, startsAt: mine.startsAt, score: mine.score) }
        return last.map { QuizLatest(roundId: $0.id, startsAt: $0.startsAt) }
    }
}

struct QuizzesPlayed: Decodable { var quizzes: [QuizPlayed] }

/// The list, kept on this device. The server knows only the quizzes of a confirmed email.
struct QuizHistory: Codable, Equatable {
    struct Kept: Codable, Equatable { var quiz: QuizPlayed; var isOfEmail: Bool }
    private(set) var kept: [Kept] = []

    var all: [QuizPlayed] { kept.map(\.quiz) }
    func has(_ round: String) -> Bool { kept.contains { $0.quiz.roundId == round } }

    mutating func set(_ quiz: QuizPlayed, isOfEmail: Bool) {
        kept = (kept.filter { $0.quiz.roundId != quiz.roundId } + [Kept(quiz: quiz, isOfEmail: isOfEmail)]).sorted { $0.quiz.startsAt > $1.quiz.startsAt }
    }

    /// All of the confirmed email.
    mutating func set(ofEmail list: [QuizPlayed]) {
        kept.removeAll(where: \.isOfEmail)
        for quiz in list { set(quiz, isOfEmail: true) }
    }

    /// Takes out those of the email, and says which they were.
    mutating func removeOfEmail() -> [String] {
        let gone = kept.filter(\.isOfEmail).map(\.quiz.roundId)
        kept.removeAll(where: \.isOfEmail)
        return gone
    }
}

/// The results this device has shown, one file for each quiz. They open without a connection, and keep the answers, which the server deletes after 30 days.
struct QuizResultFiles {
    var folder = URL.applicationSupportDirectory.appending(path: "quiz-results")

    private func file(_ round: String) -> URL { folder.appending(path: "\(round.filter { $0.isLetter || $0.isNumber || $0 == "-" }).json") }
    func read(_ round: String) -> QuizResults? { (try? Data(contentsOf: file(round))).flatMap { try? JSONDecoder().decode(QuizResults.self, from: $0) } }
    func has(_ round: String) -> Bool { FileManager.default.fileExists(atPath: file(round).path) }
    func write(_ results: QuizResults) {
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? JSONEncoder().encode(results).write(to: file(results.roundId), options: .atomic)
    }
    func remove(_ round: String) { try? FileManager.default.removeItem(at: file(round)) }
}

// MARK: - The way to them

/// On the quiz's own pages: the way to the latest quiz and to all of them.
struct QuizMine: View {
    @State private var store = QuizStore.shared

    var body: some View {
        let latest = store.latest
        QuizMineCard(latest: latest, certificate: latest.flatMap { store.certificates.of($0.roundId) })
            // The score and the certificate of a quiz whose results were not opened yet.
            .task { await store.refreshHistory() }
    }
}

/// The latest quiz, and under it all of them. Only the second for someone without any.
struct QuizMineCard: View {
    var latest: QuizLatest?
    var certificate: QuizCertificate?

    var body: some View {
        Group {
            if let latest {
                VStack(spacing: 0) {
                    NavigationLink(value: QuizStep.results(latest.roundId)) {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(latest.score == nil ? "Last quiz" : "Your last quiz").font(.footnote).foregroundStyle(Palette.muted)
                                if latest.startsAt > 0 { Text(verbatim: QuizHistoryView.day(latest.startsAt)).font(.headline).foregroundStyle(Palette.ink) }
                                Text(latest.score ?? "See who won").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.green)
                                if let certificate {
                                    Label(certificate.isReady ? "Certificate ready" : "Certificate waiting for approval", systemImage: certificate.isReady ? "rosette" : "clock")
                                        .font(.footnote.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                                        .padding(.horizontal, 10).padding(.vertical, 5).background(Palette.goldDeep.opacity(0.12), in: Capsule()).padding(.top, 4)
                                }
                            }
                            .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                            Spacer(minLength: 8)
                            Chevron()
                        }
                        .padding(.bottom, 14).contentShape(Rectangle())
                    }
                    .accessibilityHint("Shows the results")
                    Divider()
                    NavigationLink(value: QuizStep.history) {
                        HStack {
                            Label("All my quizzes and certificates", systemImage: "clock.arrow.circlepath").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.green).multilineTextAlignment(.leading)
                            Spacer(minLength: 8)
                            Chevron()
                        }
                        .frame(minHeight: 48).contentShape(Rectangle())
                    }
                }
                .buttonStyle(.plain)
                .padding(.horizontal, 14).padding(.top, 14).card(padding: 0, radius: 18)
            } else { QuizLinkRow(title: "My quizzes and certificates", symbol: "clock.arrow.circlepath", step: .history) }
        }
    }
}

// MARK: - The page

/// Every quiz someone took part in, the latest first, then certificates without a quiz of theirs. An email can be confirmed here too.
struct QuizHistoryView: View {
    @Binding var path: [QuizStep]
    @State private var store = QuizStore.shared
    @State private var hasAsked = false

    var body: some View {
        QuizPage(title: "My quizzes") {
            let quizzes = store.history.all, others = store.certificates.all.filter { !store.history.has($0.roundId) }
            ForEach(quizzes) { quiz in card(quiz, store.certificates.of(quiz.roundId)) }
            ForEach(others) { one in
                VStack(alignment: .leading, spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(one.course).font(.headline).foregroundStyle(Palette.ink)
                        Text(one.kind == .course ? "Course completion" : one.kind == .both ? "Course and quiz" : "Quiz").font(.subheadline).foregroundStyle(Palette.muted)
                    }
                    certificate(one)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()
            }
            if quizzes.isEmpty, others.isEmpty {
                if hasAsked { Text(store.hasToken ? "No quizzes yet" : "No quizzes on this device yet").font(.headline).foregroundStyle(Palette.ink) } else { ProgressView().frame(maxWidth: .infinity) }
            }
            if store.hasToken {
                Text("Quizzes and certificates for \(store.email) are shown here.").font(.subheadline).foregroundStyle(Palette.muted)
            } else { QuizConfirmEmail(isFirst: quizzes.isEmpty && others.isEmpty) }
        } foot: { EmptyView() }
        .task { await refresh() }
        .refreshable { await refresh() }
    }

    static func day(_ time: Int64) -> String { QuizDate.date(time).formatted(.dateTime.day().month(.wide).year().locale(Locale(identifier: "en_GB"))) }

    private func refresh() async {
        await store.refreshHistory()
        hasAsked = true
    }

    private func card(_ quiz: QuizPlayed, _ certificate: QuizCertificate?) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Button { path.append(.results(quiz.roundId)) } label: {
                HStack {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(quiz.title).font(.headline).foregroundStyle(Palette.ink)
                        Text(verbatim: Self.day(quiz.startsAt)).font(.subheadline).foregroundStyle(Palette.muted)
                        Text(quiz.score).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.green)
                    }
                    .multilineTextAlignment(.leading)
                    Spacer()
                    Chevron()
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Shows the results")
            if let certificate { self.certificate(certificate) }
        }
        .card()
    }

    private func certificate(_ one: QuizCertificate) -> some View {
        Button { path.append(.certificate(one.roundId)) } label: {
            Label(one.isReady ? "Certificate" : "Certificate: waiting for approval", systemImage: one.isReady ? "rosette" : "clock")
                .font(.subheadline.weight(.semibold)).foregroundStyle(one.isReady ? Palette.green : Palette.goldDeep)
                .frame(maxWidth: .infinity, minHeight: 44).background((one.isReady ? Palette.green : Palette.goldDeep).opacity(0.12), in: Capsule()).contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
