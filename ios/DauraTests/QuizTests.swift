import PDFKit
import UserNotifications
import XCTest
@testable import Daura

/// Daura Live Quiz: the contract, the card's states, the countdown, a round, and the reminders. All questions are made up.
final class QuizTests: XCTestCase {
    private let start: Int64 = 1_800_000_000_000
    private let minute: Int64 = 60_000

    private func json(state: String = "open", on: Bool = true, me: String = "null", last: String = "null", lastAt: Int64? = nil, round: Bool = true) -> String {
        let one = """
        {"id":"r1","startsAt":\(start),"joinOpensAt":\(start - minute),"registerClosesAt":\(start - minute),"state":"\(state)",
         "questions":25,"answerSeconds":22,"points":10,"joined":128,"languages":["en","ur"],"later":"ignored"}
        """
        return """
        {"serverTime":\(start - 86_400_000),"on":\(on),"title":"Daura Live Quiz","rules":null,"round":\(round ? one : "null"),
         "following":{"id":"r2","startsAt":\(start + 604_800_000)},"lastResults":\(last),"lastResultsStartsAt":\(lastAt.map(String.init) ?? "null"),"me":\(me),"new":{"field":1}}
        """
    }

    private func next(_ text: String) throws -> QuizNext { try JSONDecoder().decode(QuizNext.self, from: Data(text.utf8)) }
    /// The server shows results only to a registered player and to who joined that round.
    func testResultsAreOfferedOnlyToWhoMaySeeThem() throws {
        let last = json(last: #""r0""#, lastAt: start, round: false), registered = json(me: me(false), last: #""r0""#, lastAt: start, round: false)
        XCTAssertEqual(try moment(start + minute, last), .unplanned)
        XCTAssertNil(QuizMoment.results(start, try next(last), QuizMemory()))
        XCTAssertEqual(try moment(start + minute, last, joined: ["r0"]), .finished(results: "r0", next: nil))
        XCTAssertEqual(try moment(start + minute, registered), .finished(results: "r0", next: nil))
    }

    private func me(_ registered: Bool, _ enrolled: Bool = false, following: Bool = false) -> String {
        #"{"name":"Bilal","email":"bilal@example.com","registered":\#(registered),"enrolled":\#(enrolled),"followingRegistered":\#(following)}"#
    }

    // MARK: The contract

    func testUnitTestsReachNoService() { XCTAssertEqual(QuizAPI.base?.host(), "127.0.0.1") }

    func testNextIsRead() throws {
        let read = try next(json(me: me(true, true)))
        XCTAssertEqual(read.round?.state, .open)
        XCTAssertEqual(read.me?.enrolled, true)
        XCTAssertEqual(read.followingTarget?.joinOpensAt, start + 604_800_000 - minute)
        XCTAssertEqual(try next(json(state: "something new")).round?.state, .unknown)
        XCTAssertEqual(try JSONDecoder().decode(QuizNext.self, from: JSONEncoder().encode(read)), read)
    }

    func testMessagesAreRead() throws {
        let welcome = QuizMessage.read(#"{"type":"welcome","serverTime":5,"startsAt":9,"key":"k","joined":3,"total":25,"languages":["ur"],"me":{"name":"Omar","registered":false,"enrolled":false}}"#)
        XCTAssertEqual(welcome?.serverTime, 5)
        guard case .welcome(let body) = welcome?.message else { return XCTFail() }
        XCTAssertEqual(body.key, "k")
        XCTAssertEqual(QuizMessage.read(#"{"type":"count","joined":7}"#)?.message, .count(7))
        XCTAssertEqual(QuizMessage.read(#"{"type":"accepted","index":2,"choice":"b"}"#)?.message, .accepted(index: 2, choice: "b"))
        XCTAssertEqual(QuizMessage.read(#"{"type":"error","code":"full","message":"No room"}"#)?.message, .error(code: "full", message: "No room"))
        XCTAssertNil(QuizMessage.read("pong"))
        XCTAssertNil(QuizMessage.read(#"{"type":"confetti"}"#))
        XCTAssertEqual(QuizMessage.read(#"{"type":"closed","serverTime":1,"index":0,"yourChoice":null,"until":4}"#)?.message, .closed(QuizClosed(index: 0, yourChoice: nil, until: 4)))
    }

    func testResultsAreRead() throws {
        let text = """
        {"roundId":"r1","title":"Daura Live Quiz","startsAt":1,"questions":1,"prizePlayers":2,"languages":["en"],"winners":[{"place":1,"name":"A","points":10},{"place":1,"name":"B","points":10}],
         "me":{"name":"Omar","registered":false,"enrolled":false,"points":0,"right":0,"total":1,"averageMs":null,"place":null},
         "review":[{"index":0,"text":{"en":"Q","ur":"","roman":""},"options":[{"id":"a","text":{"en":"One","ur":"","roman":""}}],"correct":"a","yourChoice":null,"chapter":4,"lesson":null}]}
        """
        let results = try JSONDecoder().decode(QuizResults.self, from: Data(text.utf8))
        XCTAssertNil(results.me?.averageMs)
        XCTAssertEqual(results.winners.map(\.place), [1, 1])
        XCTAssertEqual(results.winners.map(\.isPrize), [true, true], "an older server says nothing: everyone shown is a winner")
        // A spot the prize players left shows somebody who just played.
        let shown = try JSONDecoder().decode([QuizResults.Winner].self, from: Data(#"[{"place":1,"name":"A","points":10,"prize":true},{"place":2,"name":"B","points":30,"prize":false}]"#.utf8))
        XCTAssertEqual(shown.map(\.isPrize), [true, false])
        XCTAssertEqual([results.me?.right, results.wrong, results.missed], [0, 0, 1])
        var answered = results
        answered.review[0].yourChoice = "b"
        XCTAssertEqual([answered.wrong, answered.missed], [1, 0])
    }

    /// The server gives a prize player with no right answer a place, and no winners.
    func testNobodyWinsWithoutARightAnswer() throws {
        func results(_ points: Int, players: Int) throws -> QuizResults {
            try JSONDecoder().decode(QuizResults.self, from: Data("""
            {"roundId":"r1","title":"Q","startsAt":1,"questions":0,"prizePlayers":\(players),"winners":[],"review":[],
             "me":{"name":"Omar","registered":true,"enrolled":true,"points":\(points),"right":0,"total":1,"averageMs":null,"place":1}}
            """.utf8))
        }
        XCTAssertNil(try results(0, players: 1).place)
        XCTAssertEqual(try results(10, players: 1).place, 1)
        XCTAssertTrue(try results(0, players: 1).nobody.hasPrefix("Nobody won"))
        XCTAssertTrue(try results(0, players: 0).nobody.hasPrefix("There were no prize players"))
    }

    func testTextFallsBackToEnglish() {
        let text = QuizText(en: "Hands", ur: "", roman: "Haath")
        XCTAssertEqual(text[.urdu], "Hands")
        XCTAssertEqual(text[.roman], "Haath")
        XCTAssertFalse(text.shown(.urdu).isUrdu)
        XCTAssertTrue(QuizText(en: "", ur: "ہاتھ").shown(.english).isUrdu) // a round in Urdu only
        XCTAssertEqual(QuizLanguages.read(["en", "ur", "fr"]), [.english, .urdu])
        XCTAssertEqual(QuizLanguages.read(nil).count, 3)
        XCTAssertEqual(207.quizDigits(true), "۲۰۷")
    }

    func testLanguageSelectedAtFirst() {
        func pick(_ quiz: SalahLanguage?, _ learn: SalahLanguage?, _ isPhoneUrdu: Bool, _ allowed: [SalahLanguage]) -> SalahLanguage {
            QuizLanguages.pick(quiz: quiz, learn: learn, isPhoneUrdu: isPhoneUrdu, from: allowed)
        }
        let all: [SalahLanguage] = [.english, .urdu, .roman]
        XCTAssertEqual(pick(.roman, .urdu, true, all), .roman)
        XCTAssertEqual(pick(nil, .roman, true, all), .roman)
        XCTAssertEqual(pick(nil, nil, true, all), .urdu)
        XCTAssertEqual(pick(nil, nil, false, all), .english)
        // The earlier choice is not allowed any more.
        XCTAssertEqual(pick(.roman, .urdu, false, [.english, .urdu]), .urdu)
        XCTAssertEqual(pick(.roman, nil, false, [.english, .urdu]), .english)
        XCTAssertEqual(pick(.english, nil, false, [.urdu, .roman]), .urdu)
        // One allowed.
        for one in all { XCTAssertEqual(pick(.roman, .urdu, true, [one]), one) }
    }

    func testQuestionIsShownInTheChosenLanguage() {
        let text = QuizText(en: "Hands", ur: "ہاتھ", roman: "Haath")
        XCTAssertEqual([SalahLanguage.english, .urdu, .roman].map { text[$0] }, ["Hands", "ہاتھ", "Haath"])
        XCTAssertTrue(text.shown(.urdu).isUrdu)
        XCTAssertFalse(text.shown(.roman).isUrdu)
    }

    // MARK: The card

    private func moment(_ now: Int64, _ text: String, joined: Set<String> = [], seen: String? = nil, question: Int? = nil) throws -> QuizMoment {
        QuizMoment.at(now, next: try next(text), memory: QuizMemory(joined: joined, seen: seen, question: question))
    }

    func testCardIsHidden() throws {
        XCTAssertEqual(QuizMoment.at(start, next: nil, memory: QuizMemory()), .hidden)
        XCTAssertEqual(try moment(start, json(on: false)), .hidden)
        XCTAssertEqual(try moment(start, json(on: false, round: false)), .hidden)
    }

    /// On, and no quiz planned: usual after a quiz.
    func testCardWithoutADate() throws {
        XCTAssertEqual(try moment(start, json(round: false)), .unplanned)
        XCTAssertEqual(try moment(start, json(me: me(false), round: false)), .unplanned)
        let week: Int64 = 7 * 86_400_000, text = json(last: #""r0""#, lastAt: start, round: false)
        XCTAssertEqual(try moment(start + week - 1, text, joined: ["r0"]), .finished(results: "r0", next: nil))
        XCTAssertEqual(try moment(start + week, text), .unplanned)
        XCTAssertEqual(try moment(start + minute, text, seen: "r0"), .unplanned)
        XCTAssertNil(QuizMoment.change(after: start, next: try next(text)))
    }

    func testCardBefore() throws {
        let before = start - 86_400_000, round = try XCTUnwrap(next(json()).target)
        XCTAssertEqual(try moment(before, json()), .open(round))
        XCTAssertEqual(try moment(before, json(me: me(false))), .open(round))
        XCTAssertEqual(try moment(before, json(me: me(true))), .registered(round, enrolled: false))
        XCTAssertEqual(try moment(before, json(me: me(true, true))), .registered(round, enrolled: true))
    }

    func testCardWithEarlierResults() throws {
        let before = start - 86_400_000, round = try XCTUnwrap(next(json()).target)
        XCTAssertEqual(try moment(before, json(last: #""r0""#, lastAt: before - 86_400_000), joined: ["r0"]), .finished(results: "r0", next: round))
        XCTAssertEqual(try moment(before, json(last: #""r0""#, lastAt: before - 86_400_000), seen: "r0"), .open(round))
        XCTAssertEqual(try moment(before, json(last: #""r0""#, lastAt: before - 6 * 86_400_000), joined: ["r0"]), .finished(results: "r0", next: round))
        XCTAssertEqual(try moment(before, json(last: #""r0""#, lastAt: before - 7 * 86_400_000)), .open(round)) // no longer news
        XCTAssertEqual(try moment(start - minute, json(last: #""r0""#, lastAt: before)), .joining(round, registered: false, joined: 128))
        XCTAssertEqual(try moment(before, json(me: me(true), last: #""r0""#)), .registered(round, enrolled: false))
    }

    /// The time alone moves the card on, also while the server cannot be reached.
    func testCardInTheLastMinuteAndAfter() throws {
        let text = json(), round = try XCTUnwrap(next(text).target), after = try next(text).followingTarget
        XCTAssertEqual(try moment(start - minute - 1, text), .open(round))
        XCTAssertEqual(try moment(start - minute, text), .joining(round, registered: false, joined: 128))
        XCTAssertEqual(try moment(start - 1, json(me: me(true))), .joining(round, registered: true, joined: 128))
        XCTAssertEqual(try moment(start, text), .missed(next: after, registered: false))
        XCTAssertEqual(try moment(start, json(me: me(false, following: true))), .missed(next: after, registered: true))
        XCTAssertEqual(try moment(start, text, joined: ["r1"]), .playing(round: "r1", question: 1, total: 25))
        XCTAssertEqual(try moment(start + 6 * 24_000 + 5, text, joined: ["r1"]), .playing(round: "r1", question: 7, total: 25))
        XCTAssertEqual(try moment(start + 6 * 24_000 + 5, text, joined: ["r1"], question: 6), .playing(round: "r1", question: 6, total: 25))
        XCTAssertEqual(try moment(start + 600_000, text, joined: ["r1"]), .playing(round: "r1", question: 25, total: 25))
        XCTAssertEqual(try moment(start + 660_000, text, joined: ["r1"]), .finished(results: "r1", next: after))
        XCTAssertEqual(try moment(start + 660_000, text, seen: "r1"), .open(try XCTUnwrap(after)))
        XCTAssertEqual(try moment(start + 660_000, json(me: me(true, following: true))), .registered(try XCTUnwrap(after), enrolled: false))
        XCTAssertEqual(try moment(start + 1, json(state: "finished"), joined: ["r1"]), .finished(results: "r1", next: after))
        XCTAssertEqual(try moment(start - minute, json(state: "cancelled")), .cancelled(next: after, registered: false))
    }

    /// Whoever did not join can still do so until the last question is on.
    func testCardForJoiningLate() throws {
        func text(_ index: Int, _ opensAt: Int64, me: String = "null", state: String = "running") -> String {
            json(state: state, me: me).replacingOccurrences(of: #""later":"ignored""#, with: #""current":{"index":\#(index),"opensAt":\#(opensAt)}"#)
        }
        let round = try XCTUnwrap(next(json()).target), after = try next(json()).followingTarget
        // The server was last asked before the start.
        XCTAssertEqual(try moment(start, text(0, start, state: "joining")), .late(round, registered: false, question: 1, total: 25))
        XCTAssertEqual(try moment(start + 5 * 24_000, text(0, start, me: me(true))), .late(round, registered: true, question: 6, total: 25))
        // Held up by a minute: the server's word counts, and time goes on from there.
        let held = start + 5 * 24_000 + minute
        XCTAssertEqual(try moment(held + 23_999, text(5, held)), .late(round, registered: false, question: 6, total: 25))
        XCTAssertEqual(try moment(held + 24_000, text(5, held)), .late(round, registered: false, question: 7, total: 25))
        XCTAssertEqual(try moment(held, text(5, held), joined: ["r1"]), .playing(round: "r1", question: 6, total: 25))
        XCTAssertEqual(try moment(start + 24 * 24_000 - 1, text(0, start)), .late(round, registered: false, question: 24, total: 25))
        XCTAssertEqual(try moment(start + 24 * 24_000, text(0, start)), .missed(next: after, registered: false))
        XCTAssertEqual([1, 24, 25].map { QuizProgress.left($0, of: 25) }, ["24 questions left", "1 question left", "Last question"])
    }

    func testJoiningLate() throws {
        func welcome(_ more: String) throws -> QuizWelcome {
            let read = QuizMessage.read(#"{"type":"welcome","serverTime":5,"startsAt":1000,"key":"k","joined":3,"total":15,"me":{"name":"Omar","registered":false,"enrolled":false}\#(more)}"#)
            guard case .welcome(let welcome) = read?.message else { throw CocoaError(.coderReadCorrupt) }
            return welcome
        }
        let late = try welcome(#","first":6,"firstOpensAt":90000"#)
        XCTAssertEqual(late.lateWords, "You joined late, so you play the 9 questions that are left: 7 to 15")
        XCTAssertEqual(try welcome(#","first":14,"firstOpensAt":90000"#).lateWords, "You joined late, so you play the last question")
        XCTAssertNil(try welcome("").lateWords)
        XCTAssertNil(try welcome(#","first":0,"firstOpensAt":1000"#).lateWords)
        XCTAssertEqual(try welcome("").opensAt, 1000)
        var play = QuizPlay()
        play.hear(.welcome(late))
        // Waiting for a first question that is still to come is no lost connection.
        XCTAssertFalse(play.isOverdue(now: 92_000))
        XCTAssertTrue(play.isOverdue(now: 94_000))
        // A word about a question from before is not for this player.
        play.hear(.closed(QuizClosed(index: 5, yourChoice: nil, until: 90_000)))
        XCTAssertEqual(play.phase, .waiting)

        func winner(_ place: Int?, points: Int = 50, isNews: Bool = true) -> Int? {
            QuizWinnerView.place(QuizResults(roundId: "r", title: "Q", startsAt: 0, questions: 5, winners: [], me: .init(name: "Omar", registered: true, enrolled: true, points: points, right: 5, total: 5, place: place), review: []), isNews: isNews)
        }
        XCTAssertEqual([winner(1), winner(2), winner(3)], [1, 2, 3])
        XCTAssertEqual([winner(4), winner(nil), winner(1, points: 0), winner(1, isNews: false)], [nil, nil, nil, nil], "no page before the results")
        let results = QuizResults(roundId: "r1", title: "Q", startsAt: 0, questions: 15, winners: [], me: .init(name: "Omar", registered: false, enrolled: false, points: 70, right: 7, total: 9, first: 6), review: [])
        XCTAssertEqual(results.lateness, "You joined at question 7")
        XCTAssertEqual(results.wrong, 2)
    }

    func testServerIsAskedWhenTheCardChanges() throws {
        let next = try next(json())
        XCTAssertEqual(QuizMoment.change(after: start - 86_400_000, next: next), start - minute)
        XCTAssertEqual(QuizMoment.change(after: start - minute, next: next), start)
        XCTAssertEqual(QuizMoment.change(after: start, next: next), start + 600_000)
        XCTAssertNil(QuizMoment.change(after: start + 660_000, next: next))
        XCTAssertNil(QuizMoment.change(after: 0, next: nil))
    }

    // MARK: The countdown

    func testClockFollowsTheServer() {
        var clock = QuizClock()
        XCTAssertNil(clock.now(ticks: 0))
        clock.set(50_000, sent: 1000, received: 1200) // 100 ms each way
        XCTAssertEqual(clock.now(ticks: 1200), 50_100)
        XCTAssertEqual(clock.now(ticks: 2200), 51_100)
        // Messages: the quickest one counts, a slow one does not set the time back.
        clock.hear(59_150, received: 10_300)
        clock.hear(60_000, received: 11_050)
        clock.hear(61_000, received: 13_000)
        XCTAssertEqual(clock.now(ticks: 13_000), 62_050)
        // A slow connection, two seconds each way: known from the ping, not taken for the server's time.
        var slow = QuizClock()
        slow.hear(50_000, received: 2000)
        XCTAssertEqual(slow.now(ticks: 2000), 50_000)
        slow.hear(trip: 4000)
        XCTAssertEqual(slow.now(ticks: 2000), 52_000)
        slow.hear(trip: 5000)
        XCTAssertEqual(slow.now(ticks: 2000), 52_000)
    }

    func testSeconds() {
        XCTAssertEqual(QuizClock.seconds(until: 20_000, now: 0), 20)
        XCTAssertEqual(QuizClock.seconds(until: 20_000, now: 1), 20)
        XCTAssertEqual(QuizClock.seconds(until: 20_000, now: 19_999), 1)
        XCTAssertEqual(QuizClock.seconds(until: 20_000, now: 20_000), 0)
        XCTAssertEqual(QuizClock.seconds(until: 20_000, now: 99_000), 0)
        XCTAssertEqual(QuizClock.text(42), "0:42")
        XCTAssertEqual(QuizClock.text(605), "10:05")
        XCTAssertEqual(QuizClock.spoken(61), "1 minute 1 second")
        XCTAssertEqual(QuizClock.spoken(0), "0 seconds")
        XCTAssertEqual(QuizClock.share(from: 0, to: 10, now: 4), 0.6)
        XCTAssertEqual(QuizClock.share(from: 0, to: 10, now: -5), 1)
        XCTAssertEqual(QuizDate.wait(until: 2 * 86_400_000, now: 0), "2 days")
        XCTAssertEqual(QuizDate.wait(until: 3_600_000, now: 0), "1 hour")
        XCTAssertEqual(QuizDate.wait(until: 61_000, now: 0), "2 minutes")
        XCTAssertEqual([1, 2, 3, 4, 11, 12, 13, 21, 112].map(quizOrdinal), ["1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "112th"])
        XCTAssertEqual(QuizDate.day(1_799_269_200_000, zone: .gmt), "Wednesday 6 January")
        // A quiz still to come: "Today" and "Tomorrow" by the calendar day, the date for any other day.
        let quiz: Int64 = 1_799_269_200_000, hour: Int64 = 3_600_000 // Wednesday 6 January 2027, 21:00 GMT
        XCTAssertEqual(QuizDate.comingDay(quiz, now: quiz - 20 * hour, zone: .gmt), "Today")
        XCTAssertEqual(QuizDate.comingDay(quiz, now: quiz - 22 * hour, zone: .gmt), "Tomorrow", "2 hours less than a day, but the day before")
        XCTAssertEqual(QuizDate.comingDay(quiz, now: quiz - 22 * hour, inSentence: true, zone: .gmt), "tomorrow")
        XCTAssertEqual(QuizDate.comingDay(quiz, now: quiz - 46 * hour, zone: .gmt), "Wednesday 6 January")
        XCTAssertEqual(QuizDate.comingDay(quiz, now: quiz + 4 * hour, zone: .gmt), "Wednesday 6 January", "never for a day that has passed")
        XCTAssertEqual(QuizDate.comingDay(quiz, now: quiz - 20 * hour, zone: TimeZone(secondsFromGMT: 5 * 3600)!), "Tomorrow", "by the player's own calendar: there the quiz is on the 7th")
        XCTAssertEqual(QuizDate.comingOn(quiz, now: quiz - hour, zone: .gmt), "today")
        XCTAssertEqual(QuizDate.comingOn(quiz, now: quiz - 72 * hour, zone: .gmt), "on Wednesday")
        XCTAssertTrue(QuizDate.coming(quiz, now: quiz - hour, zone: .gmt).hasPrefix("Today, "))
        XCTAssertTrue(QuizDate.comingShort(quiz, now: quiz - 30 * hour, zone: .gmt).hasPrefix("tomorrow at "))
        XCTAssertTrue(QuizDate.comingShort(quiz, now: quiz - 72 * hour, zone: .gmt).hasPrefix("on Wednesday at "))
    }

    // MARK: Invited, and the prize place after a minute

    private func invited(_ registered: Bool = false, enrolled: Bool = false, approvesAt: Int64? = nil, rounds: String = "null") -> String {
        #"{"name":"Omar","email":"omar@example.com","registered":\#(registered),"enrolled":\#(enrolled),"followingRegistered":false,"invited":true,"approvesAt":\#(approvesAt.map(String.init) ?? "null"),"rounds":\#(rounds)}"#
    }

    func testInvitation() throws {
        let before = start - 86_400_000
        XCTAssertEqual(try next(json(me: invited())).invitation(before)?.id, "r1")
        XCTAssertNil(try next(json(me: invited())).invitation(start - minute)) // registering has closed
        XCTAssertNil(try next(json(me: invited(true))).invitation(before))
        XCTAssertNil(try next(json(me: me(false))).invitation(before)) // a server without the field
        XCTAssertNil(try next(json()).invitation(before))
        XCTAssertNil(try next(json(on: false, me: invited())).invitation(before))
        for state in ["joining", "running", "cancelled", "finished"] { XCTAssertNil(try next(json(state: state, me: invited())).invitation(before)) }
    }

    func testPrizePlaceAfterAMinute() throws {
        let now = start - 86_400_000, due = now + minute
        let waiting = try next(json(me: invited(true, approvesAt: due)))
        XCTAssertEqual(waiting.approval(of: "r1"), due)
        XCTAssertFalse(waiting.isEnrolled(in: "r1"))
        XCTAssertEqual(QuizNews.plan(waiting, now: now).map(\.time), [due + 5000])
        XCTAssertEqual(QuizNews.plan(waiting, now: now).map(\.body), ["See if your prize place is confirmed."]) // no promise
        XCTAssertEqual(QuizNews.plan(waiting, now: due + 5000), [])
        // Offline at that time, it does not say that they are not in. Asked after it was due, it does.
        XCTAssertTrue(waiting.isApproving("r1", now: due + 60 * minute))
        var asked = waiting
        asked.serverTime = due + 2000
        XCTAssertTrue(asked.isApproving("r1", now: due + 14_000))
        XCTAssertFalse(asked.isApproving("r1", now: due + 15_000))
        // One notification only: the planned one, or at once when the place is there already.
        let round = try XCTUnwrap(waiting.target)
        XCTAssertNil(QuizNews.enrolling(round, title: "Q", in: waiting))
        XCTAssertEqual(QuizNews.enrolling(round, title: "Q", in: try next(json(me: invited(true, enrolled: true))))?.title, "You’re in the prize round")
        XCTAssertEqual(QuizNews.enrolling(round, title: "Q", in: try next(json(me: me(true))))?.title, "You’re enrolled")
        // There, cancelled by the player, cancelled for all, turned off, forgotten, or not on the list: nothing waits.
        for text in [json(me: invited(true, enrolled: true)), json(me: invited(true, enrolled: true, approvesAt: due)), json(me: invited()), json(state: "cancelled", me: invited(true, approvesAt: due)),
                     json(on: false, me: invited(true, approvesAt: due)), json(), json(me: me(true))] {
            XCTAssertEqual(QuizNews.plan(try next(text), now: now), [])
        }
        // A later quiz, registered for beside this one.
        let later = #"[{"id":"a","title":"Quiz a","startsAt":\#(start + 86_400_000),"joinOpensAt":\#(start + 86_340_000),"enrolled":false,"approvesAt":\#(due)}]"#
        let two = try next(json(me: invited(rounds: later)))
        XCTAssertEqual(QuizNews.plan(two, now: now).map(\.id), [QuizNews.approvalID("a")])
        XCTAssertEqual(QuizNews.plan(two, now: now).map(\.title), ["Quiz a"])
        XCTAssertTrue(two.isRegistered(for: "a"))
        XCTAssertFalse(two.isRegistered(for: "r1"))
    }

    /// iOS can refuse a reminder though notifications are allowed. It must not be told as set then.
    @MainActor func testRefusedReminders() async throws {
        final class Center: QuizNotifying {
            var refuses: Set<String> = [], saved: [String] = []
            func add(_ request: UNNotificationRequest) async throws {
                if refuses.contains(where: request.identifier.hasSuffix) { throw NSError(domain: UNErrorDomain, code: 2003) }
                saved.append(request.identifier)
            }
        }
        let center = Center(), day: Int64 = 86_400_000
        let plan = QuizReminder.plan(["r1": QuizReminderChoice(), "a": QuizReminderChoice()], in: try next(json(me: entries(("r1", start), ("a", start + day)))), now: start - day)
        XCTAssertEqual(plan.count, 4)
        center.refuses = ["-r1"]
        var refused = QuizReminder.refusals([:], after: await QuizReminder.save(plan, to: center))
        XCTAssertEqual(refused, ["r1": 1]) // the other quiz's are saved
        XCTAssertEqual(center.saved.count, 2)
        refused = QuizReminder.refusals(refused, after: await QuizReminder.save(plan, to: center))
        XCTAssertEqual(refused, ["r1": 2]) // now the player is told
        center.refuses = []
        refused = QuizReminder.refusals(refused, after: await QuizReminder.save(plan, to: center))
        XCTAssertEqual(refused, [:])
    }

    // MARK: Certificates

    private func certificate(_ kind: String, _ result: String?, name: String = "Yusuf Sample", state: String = "ready", fixed: Bool = true, round: String = "r1") throws -> QuizCertificate {
        try JSONDecoder().decode(QuizCertificate.self, from: Data(#"""
        {"roundId":"\#(round)","title":"Q","kind":"\#(kind)","result":\#(result.map { "\"\($0)\"" } ?? "null"),"state":"\#(state)","name":"\#(name)","nameFixed":\#(fixed),
         "course":"Sifat Salat an-Nabi ﷺ Course","instructor":\#(kind == "quiz" ? "null" : "\"Shaikh Inam Ullah\""),"quizDate":\#(kind == "course" ? "null" : "\"2027-01-29\"")}
        """#.utf8))
    }

    func testCertificateWords() throws {
        XCTAssertEqual(try certificate("course", nil).sentence, ["has successfully completed the", "**Sifat Salat an-Nabi ﷺ Course**."])
        XCTAssertEqual(try certificate("both", "1").sentence, ["has completed the **Sifat Salat an-Nabi ﷺ Course**", "and passed its quiz on **29 January 2027**."])
        XCTAssertEqual(try certificate("quiz", "top10").sentence, ["has passed the quiz on **Sifat Salat an-Nabi ﷺ**."])
        XCTAssertEqual(try certificate("quiz", "top5").resultText, "Top 5")
        XCTAssertEqual(try certificate("both", "2").seal, "seal2")
        XCTAssertNil(try certificate("quiz", "top5").seal)
        XCTAssertEqual(try certificate("quiz", "top5", name: "A/B").fileName, "Certificate Sifat Salat an-Nabi A-B")
    }

    @MainActor func testCertificatePages() throws {
        for (kind, result, name) in [("course", nil, "Khadija Sample"), ("both", "1", "Yusuf Sample"), ("quiz", "top10", "Abdur-Rahman Muhammad ibn Abdullah al-Lah"), ("both", "3", "محمد عبد الرحمن")] as [(String, String?, String)] {
            let drawing = QuizCertificateDrawing(certificate: try certificate(kind, result, name: name)), document = try XCTUnwrap(CGPDFDocument(CGDataProvider(data: drawing.pdf() as CFData)!))
            XCTAssertEqual(document.numberOfPages, 1)
            let page = try XCTUnwrap(document.page(at: 1)).getBoxRect(.mediaBox)
            XCTAssertEqual(page.width, 842, accuracy: 1)
            XCTAssertEqual(page.height, 595, accuracy: 1)
            let picture = XCTAttachment(image: drawing.image())
            (picture.name, picture.lifetime) = ("certificate-\(kind)-\(result ?? "none")", .keepAlways)
            add(picture)
        }
        for name in ["course", "both", "quiz", "seal1", "seal2", "seal3", "saw", "saw-white"] { XCTAssertNotNil(QuizCertificateDrawing.picture(name), name) }
    }

    func testCertificatesKept() throws {
        var shelf = QuizCertificateShelf()
        shelf.set(try certificate("quiz", "top5", round: "name-only"), for: "name-only", isOfEmail: false)
        shelf.set(ofEmail: [try certificate("both", "1", round: "b"), try certificate("course", nil, round: "a")])
        XCTAssertEqual(shelf.all.map(\.roundId), ["b", "a", "name-only"])
        // Taken back by an admin.
        shelf.set(ofEmail: [try certificate("course", nil, round: "a")])
        XCTAssertEqual(shelf.all.map(\.roundId), ["a", "name-only"])
        XCTAssertEqual(try JSONDecoder().decode(QuizCertificateShelf.self, from: JSONEncoder().encode(shelf)), shelf)
        shelf.removeOfEmail()
        XCTAssertEqual(shelf.all.map(\.roundId), ["name-only"])
        shelf.set(nil, for: "name-only", isOfEmail: false)
        XCTAssertTrue(shelf.all.isEmpty)
    }

    func testEarlierQuizzes() throws {
        func quiz(_ id: String, _ at: Int64, points: Int = 20, place: Int? = nil) -> QuizPlayed { QuizPlayed(roundId: id, title: "Q", startsAt: at, points: points, right: 2, total: 5, place: place) }
        var history = QuizHistory()
        history.set(quiz("name-only", 2), isOfEmail: false)
        history.set(ofEmail: [quiz("c", 3), quiz("a", 1)])
        XCTAssertEqual(history.all.map(\.roundId), ["c", "name-only", "a"])
        history.set(ofEmail: [quiz("a", 1)])
        XCTAssertEqual(history.all.map(\.roundId), ["name-only", "a"])
        XCTAssertEqual(history.removeOfEmail(), ["a"])
        XCTAssertEqual(history.all.map(\.roundId), ["name-only"])
        XCTAssertEqual(quiz("a", 1, place: 2).score, "2 of 5 right · 2nd place")
        XCTAssertEqual(quiz("a", 1, points: 0, place: 1).score, "2 of 5 right")
        XCTAssertNil(QuizPlayed(QuizResults(roundId: "r", title: "Q", startsAt: 0, questions: 5, winners: [], me: nil, review: [])))
        // The one shown first on the quiz's page.
        let played = [quiz("b", 2), quiz("a", 1)]
        XCTAssertEqual(QuizLatest.of(last: ("b", 2), played: played), QuizLatest(roundId: "b", startsAt: 2, score: "2 of 5 right"))
        XCTAssertEqual(QuizLatest.of(last: ("c", 3), played: played), QuizLatest(roundId: "c", startsAt: 3), "not played")
        XCTAssertEqual(QuizLatest.of(last: ("old", 1), played: played)?.roundId, "b")
        XCTAssertEqual(QuizLatest.of(last: nil, played: played)?.roundId, "b")
        XCTAssertNil(QuizLatest.of(last: nil, played: []))
        // The results stay on the device.
        let files = QuizResultFiles(folder: URL.temporaryDirectory.appending(path: UUID().uuidString)), one = try results(3)
        files.write(one)
        XCTAssertEqual(files.read("r1"), one)
        files.remove("r1")
        XCTAssertNil(files.read("r1"))
    }

    // MARK: The report to share

    private func results(_ count: Int, name: String = "Omar", languages: String = #"["en"]"#) throws -> QuizResults {
        let text = { (en: String, ur: String) in #"{"en":"\#(en)","ur":"\#(ur)","roman":""}"# }
        let review = (0..<count).map { index in
            let choice = ["\"a\"", "\"b\"", "null"][index % 3]
            return #"{"index":\#(index),"text":\#(text("Made-up question number \(index + 1), which is long enough to need a second line on the page, is it not?", "فرضی سوال نمبر \(index + 1): ان میں سے پھل کون سا ہے؟")),"options":[{"id":"a","text":\#(text("An apple", "سیب"))},{"id":"b","text":\#(text("A chair", "کرسی"))},{"id":"c","text":\#(text("A door, which is a longer answer that needs a good deal more room than the others do on the page", "دروازہ، جو ایک لمبا جواب ہے"))},{"id":"d","text":\#(text("A stone", "پتھر"))}],"correct":"a","yourChoice":\#(choice),"chapter":\#(index % 10 + 1),"lesson":null}"#
        }.joined(separator: ",")
        return try JSONDecoder().decode(QuizResults.self, from: Data(#"""
        {"roundId":"r1","title":"Daura Live Quiz","startsAt":\#(start),"questions":\#(count),"prizePlayers":12,"languages":\#(languages),
         "winners":[{"place":1,"name":"Yusuf","points":200},{"place":2,"name":"\#(name)","points":90}],
         "me":{"name":"\#(name)","registered":true,"enrolled":true,"points":90,"right":9,"total":\#(count),"averageMs":4210,"place":2},"review":[\#(review)]}
        """#.utf8))
    }

    @MainActor func testReport() throws {
        let long = "Abdur-Rahman Muhammad"
        for (language, name, file) in [(SalahLanguage.english, long, "en"), (.urdu, "عبد الرحمن", "ur"), (.english, "", "noname")] {
            let report = QuizReport(results: try results(25, name: name, languages: #"["en","ur"]"#), language: language, device: "d1")
            let url = try report.file(), pdf = try XCTUnwrap(PDFDocument(url: url))
            XCTAssertEqual(url.lastPathComponent, "Daura Live Quiz 2027-01-15\(name.isEmpty ? "" : " " + name).pdf")
            XCTAssertGreaterThan(pdf.pageCount, 3)
            XCTAssertLessThanOrEqual(pdf.pageCount, 7)
            XCTAssertEqual(report.name, name.isEmpty ? nil : name)
            if language == .english {
                let text = try XCTUnwrap(pdf.string)
                if !name.isEmpty { XCTAssertTrue(try XCTUnwrap(pdf.page(at: 0)?.string).hasPrefix(name)) }
                for word in ["2nd", "9 of 25", "Question 25", "Your answer, right", "Right answer", "Missed", "Chapter 4", "4.2 s", "Made in the Daura app"] { XCTAssertTrue(text.contains(word), word) }
                for word in ["Yusuf", "@"] { XCTAssertFalse(text.contains(word), word) } // another player, an email
            }
            if let folder = ProcessInfo.processInfo.environment["REPORTS"] {
                let copy = URL(filePath: folder).appending(path: "report-\(file).pdf")
                try? FileManager.default.removeItem(at: copy)
                try FileManager.default.copyItem(at: url, to: copy)
            }
        }
    }

    /// What people read says "enroll", and "approved" for the prize round. Names in the code and the service stay.
    func testWording() throws {
        let folder = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent().appending(path: "Daura")
        let files = try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).filter { $0.lastPathComponent.hasPrefix("Quiz") }
        XCTAssertGreaterThan(files.count, 5)
        let names: Set = ["v1/register", "registered-", "already_registered"]
        for file in files {
            for line in try String(contentsOf: file, encoding: .utf8).split(separator: "\n") where !line.contains("///") {
                // Without the code inside the texts.
                let bare = line.replacing(/\\\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)/, with: "")
                for text in bare.matches(of: /"([^"]*)"/).map({ String($0.output.1) }) where !names.contains(text) {
                    for word in ["regist", "chosen", "prize list", "enrol ", "enrolment"] {
                        XCTAssertFalse(text.lowercased().contains(word), "\(file.lastPathComponent): \(text)")
                    }
                }
            }
        }
    }

    func testDetailsFromFamily() {
        XCTAssertEqual(QuizName.first(of: "  Omar bin Yusuf "), "Omar")
        XCTAssertEqual([QuizName.first(of: nil), QuizName.first(of: ""), QuizName.first(of: String(repeating: "a", count: 21))], ["", "", ""])
        XCTAssertEqual(QuizName.email("omar@example.com"), "omar@example.com")
        XCTAssertEqual([QuizName.email(nil), QuizName.email("abc@privaterelay.appleid.com")], ["", ""])
    }

    // MARK: A round

    private let options = ["a", "b", "c", "d"].map { QuizOption(id: $0, text: QuizText(en: $0)) }
    private func question(_ index: Int, yours: String? = nil) -> QuizMessage {
        .question(QuizQuestion(index: index, total: 5, text: QuizText(en: "Made up?"), options: options, opensAt: 1000, closesAt: 21_000, yourChoice: yours))
    }

    func testAnswerCanBeChangedUntilTheTimeIsUp() {
        var play = QuizPlay()
        play.hear(question(0))
        XCTAssertFalse(play.tap("x", now: 5000))
        XCTAssertTrue(play.tap("a", now: 5000))
        XCTAssertFalse(play.tap("a", now: 5001)) // the same one again is nothing new
        XCTAssertTrue(play.tap("b", now: 5002))
        XCTAssertEqual(play.answer, .sending)
        // The reply to the first tap does not undo the second.
        play.hear(.accepted(index: 0, choice: "a"))
        XCTAssertEqual(play.choice, "b")
        XCTAssertEqual(play.answer, .sending)
        play.hear(.accepted(index: 0, choice: "b"))
        XCTAssertEqual(play.answer, .sent)
        XCTAssertTrue(play.tap("a", now: 20_999))
        XCTAssertEqual(play.answer, .sending)
        play.hear(.accepted(index: 0, choice: "a"))
        XCTAssertFalse(play.tap("b", now: 21_000)) // locked
        XCTAssertEqual(play.choice, "a")
        play.hear(.closed(QuizClosed(index: 0, yourChoice: "a", until: 23_000)))
        XCTAssertEqual(play.phase, .closed)
        XCTAssertFalse(play.tap("b", now: 6000))
        play.hear(question(1))
        XCTAssertNil(play.choice)
        XCTAssertNil(play.closed)
        XCTAssertFalse(play.tap("a", now: 21_000)) // closed
    }

    private func ahead(_ index: Int, opens: Int64) -> QuizQuestion {
        QuizQuestion(index: index, total: 5, text: QuizText(en: "Coming?"), options: options, opensAt: opens, closesAt: opens + 10_000)
    }

    func testNextIsHeldUntilItsTime() {
        var play = QuizPlay()
        play.hear(.next(ahead(0, opens: 1000)))
        play.open(now: 999)
        XCTAssertNil(play.question)
        XCTAssertEqual(play.opensNext, 1000)
        play.open(now: 1000)
        XCTAssertEqual(play.question?.index, 0)
        XCTAssertNil(play.opensNext)
        // Answered before the server's own `question` came, which changes the times and nothing else.
        XCTAssertTrue(play.tap("b", now: 1100))
        play.hear(.late(index: 0)) // it came too early there: to be sent again
        XCTAssertEqual(play.answer, .sending)
        play.hear(.question(ahead(0, opens: 1200)))
        XCTAssertEqual([play.choice], ["b"])
        XCTAssertEqual(play.answer, .sending)
        XCTAssertEqual(play.question?.closesAt, 11_200)
        play.hear(.accepted(index: 0, choice: "b"))
        // In the pause the old one stays on the screen.
        play.hear(.closed(QuizClosed(index: 0, yourChoice: "b", until: 13_200)))
        play.hear(.next(ahead(1, opens: 13_200)))
        play.open(now: 13_199)
        XCTAssertEqual(play.question?.index, 0)
        XCTAssertEqual(play.lines(now: 13_199), ["Answer sent", "Next question"])
        // The connection dropped in the pause: what comes again does not reopen or clear anything.
        play.hear(.question(ahead(0, opens: 1200)))
        XCTAssertEqual(play.phase, .closed)
        play.open(now: 13_200)
        XCTAssertEqual(play.question?.index, 1)
        XCTAssertNil(play.choice)
        XCTAssertTrue(play.tap("c", now: 13_300))
        play.hear(.question(ahead(0, opens: 1200)))
        play.hear(.closed(QuizClosed(index: 0, yourChoice: "b", until: 13_200)))
        play.hear(.next(ahead(1, opens: 13_200)))
        XCTAssertEqual(play.question?.index, 1)
        XCTAssertEqual(play.choice, "c")
        XCTAssertNil(play.opensNext)
    }

    /// The server was held up: `question` comes with later times than `next` gave, after the time ran out here.
    func testQuestionOpensAgainWithLaterTimes() {
        var missed = QuizPlay()
        missed.hear(.next(ahead(0, opens: 1000)))
        missed.open(now: 1000)
        var tapped = missed
        XCTAssertEqual(missed.lines(now: 11_500), ["Time is up"])
        XCTAssertFalse(missed.tap("a", now: 11_500))
        missed.hear(.question(ahead(0, opens: 13_000)))
        XCTAssertEqual(missed.lines(now: 13_000), ["You can change your answer until time is up."])
        XCTAssertTrue(missed.tap("a", now: 13_100))
        // Tapped meanwhile, and refused as too early: the same answer goes on being sent.
        XCTAssertTrue(tapped.tap("b", now: 2000))
        tapped.hear(.late(index: 0))
        tapped.hear(.question(ahead(0, opens: 13_000)))
        XCTAssertEqual(tapped.choice, "b")
        XCTAssertEqual(tapped.answer, .sending)
        // Too late by the server's own times, which then moved: it can be given again.
        tapped.hear(.late(index: 0))
        XCTAssertEqual(tapped.answer, .late)
        tapped.hear(.question(ahead(0, opens: 15_000)))
        XCTAssertNil(tapped.choice)
        XCTAssertTrue(tapped.tap("c", now: 15_100))
        // One that was accepted stays.
        tapped.hear(.accepted(index: 0, choice: "c"))
        var again = ahead(0, opens: 16_000)
        again.yourChoice = "c"
        tapped.hear(.question(again))
        XCTAssertEqual(tapped.answer, .sent)
        XCTAssertTrue(tapped.tap("a", now: 16_100))
    }

    /// By this device's clock the question comes too early: the server is right.
    func testQuestionBeforeItsTimeCounts() {
        var play = QuizPlay()
        play.hear(.next(ahead(0, opens: 1000)))
        play.hear(.question(ahead(0, opens: 1000)))
        XCTAssertEqual(play.phase, .question)
        XCTAssertNil(play.opensNext)
        XCTAssertTrue(play.tap("a", now: 700))
        play.hear(.cancelled)
        play.hear(.next(ahead(1, opens: 2000)))
        XCTAssertNil(play.opensNext)
    }

    func testComingBack() {
        // The tap was lost with the connection: it is still to be sent.
        var play = QuizPlay()
        play.hear(question(3))
        _ = play.tap("c", now: 2000)
        play.hear(question(3))
        XCTAssertEqual(play.choice, "c")
        XCTAssertEqual(play.answer, .sending)
        // The server only has the one before the change, which is still on its way.
        play.hear(question(3, yours: "d"))
        XCTAssertEqual(play.choice, "c")
        XCTAssertEqual(play.answer, .sending)
        play.hear(.accepted(index: 3, choice: "c"))
        play.hear(question(3, yours: "c"))
        XCTAssertEqual(play.answer, .sent)
        // The change never arrived: the one before counts.
        XCTAssertTrue(play.tap("a", now: 20_900))
        play.hear(.closed(QuizClosed(index: 3, yourChoice: "c", until: 23_000)))
        XCTAssertEqual(play.choice, "c")
        XCTAssertEqual(play.pause, .answered)
        // After the app was stopped, the server knows.
        var stopped = QuizPlay()
        stopped.hear(question(3, yours: "d"))
        XCTAssertEqual(stopped.choice, "d")
        XCTAssertEqual(stopped.answer, .sent)
        // Back in the pause: the question, then that it is closed.
        var fresh = QuizPlay()
        fresh.hear(question(4))
        fresh.hear(.closed(QuizClosed(index: 4, yourChoice: nil, until: 23_000)))
        XCTAssertEqual(fresh.phase, .closed)
        XCTAssertEqual(fresh.answer, .none)
        XCTAssertFalse(fresh.tap("a", now: 5000))
    }

    func testLateAndRefused() {
        var play = QuizPlay()
        play.hear(question(0))
        _ = play.tap("a", now: 20_999)
        play.hear(.late(index: 0))
        XCTAssertEqual(play.answer, .late)
        play.hear(.closed(QuizClosed(index: 0, yourChoice: nil, until: 23_000)))
        XCTAssertEqual(play.answer, .late)
        play.hear(.cancelled)
        XCTAssertTrue(play.isOver)
        var refused = QuizPlay()
        refused.hear(.error(code: "full", message: ""))
        XCTAssertTrue(refused.isOver)
        XCTAssertTrue({ var play = QuizPlay(); play.hear(question(0)); return play.isOverdue(now: 25_001) }())
    }

    /// 10 or 20 seconds, answered early or not: the question stays, and the pause ends when the server says.
    func testTheWholeTimeAndThePause() {
        for seconds: Int64 in [10, 20] {
            let end = 1000 + seconds * 1000
            let ask = QuizQuestion(index: 0, total: 2, text: QuizText(en: "Made up?"), options: options, opensAt: 1000, closesAt: end)
            var early = QuizPlay(), missed = QuizPlay()
            early.hear(.question(ask))
            missed.hear(.question(ask))
            XCTAssertTrue(early.tap("a", now: 2000))
            early.hear(.accepted(index: 0, choice: "a"))
            XCTAssertEqual(early.phase, .question)
            XCTAssertEqual(early.lines(now: 2100), ["Answer sent. You can still change it."])
            XCTAssertEqual(early.lines(now: end + 100), ["Answer sent"])
            XCTAssertEqual(QuizClock.seconds(until: ask.closesAt, now: 1000), Int(seconds))
            XCTAssertEqual(missed.lines(now: end - 1), ["You can change your answer until time is up."])
            XCTAssertEqual(missed.lines(now: end), ["Time is up"])
            XCTAssertFalse(missed.tap("a", now: end))
            early.hear(.closed(QuizClosed(index: 0, yourChoice: "a", until: end + 2000)))
            missed.hear(.closed(QuizClosed(index: 0, yourChoice: nil, until: end + 2000)))
            XCTAssertEqual(early.lines(now: end + 500), ["Answer sent", "Next question"])
            XCTAssertEqual(missed.lines(now: end + 500), ["Time is up", "Next question"])
        }
        var last = QuizPlay()
        last.hear(question(4))
        last.hear(.closed(QuizClosed(index: 4, yourChoice: nil, until: 23_000)))
        XCTAssertEqual(last.lines(now: 21_500), ["Time is up", "Working out the results…"])
    }

    /// In the pause: that the answer is in or that the question was missed, and never whether it was right.
    func testThePauseSaysWhatHappenedAndWhatComes() {
        var answered = QuizPlay(), missed = QuizPlay(), late = QuizPlay(), last = QuizPlay()
        for index in [0, 4] {
            var play = QuizPlay()
            play.hear(question(index))
            XCTAssertNil(play.pause)
            XCTAssertNil(play.pauseWords)
            if index == 0 { (answered, missed, late) = (play, play, play) } else { last = play }
        }
        XCTAssertTrue(answered.tap("a", now: 5000))
        answered.hear(.accepted(index: 0, choice: "a"))
        XCTAssertNil(answered.pause) // not before the time is over
        answered.hear(.closed(QuizClosed(index: 0, yourChoice: "a", until: 23_000)))
        XCTAssertEqual(answered.pause, .answered)
        XCTAssertEqual(answered.pauseWords?.title, "Answer submitted")
        XCTAssertEqual(answered.pauseWords?.next, "Loading the next question")

        missed.hear(.closed(QuizClosed(index: 0, yourChoice: nil, until: 23_000)))
        XCTAssertEqual(missed.pause, .missed)
        XCTAssertEqual(missed.pauseWords?.title, "You missed this one")
        XCTAssertEqual(missed.pauseWords?.text, "No worries, the quiz is still on. Get ready for the next one.")

        // Tapped, but the server did not take it any more.
        XCTAssertTrue(late.tap("a", now: 20_900))
        late.hear(.closed(QuizClosed(index: 0, yourChoice: nil, until: 23_000)))
        XCTAssertEqual(late.pause, .missed)

        last.hear(.closed(QuizClosed(index: 4, yourChoice: nil, until: 23_000)))
        XCTAssertEqual(last.pauseWords?.text, "No worries. Your results are on their way.")
        XCTAssertEqual(last.pauseWords?.next, "Working out the results")
        for words in [answered.pauseWords, missed.pauseWords, last.pauseWords] {
            let all = [words?.title, words?.text, words?.next].compactMap { $0 }.joined(separator: " ").lowercased()
            XCTAssertFalse(all.contains("correct") || all.contains("wrong") || all.contains("right answer is"))
        }
        // The next question ends the pause.
        answered.hear(question(1))
        XCTAssertNil(answered.pause)
    }

    /// After the question closed the server's word counts, whatever it holds.
    func testAcceptedCountsAfterClosing() {
        var other = QuizPlay(), after = QuizPlay()
        for play in [0, 1] {
            var one = QuizPlay()
            one.hear(question(0))
            XCTAssertTrue(one.tap("a", now: 5000))
            if play == 0 { other = one } else { after = one }
        }
        other.hear(.closed(QuizClosed(index: 0, yourChoice: nil, until: 23_000)))
        other.hear(.accepted(index: 0, choice: "b"))
        XCTAssertEqual([other.choice], ["b"])
        XCTAssertEqual(other.answer, .sent)
        after.hear(.closed(QuizClosed(index: 0, yourChoice: nil, until: 23_000)))
        after.hear(.accepted(index: 0, choice: "a"))
        XCTAssertEqual(after.answer, .sent)
        XCTAssertEqual(after.lines(now: 21_500), ["Answer sent", "Next question"])
    }

    /// Several quizzes are planned: the next one takes the place of the one that ended.
    func testAnotherQuizTakesThePlace() throws {
        let second = json(me: me(false), last: #""r0""#, lastAt: start - 86_400_000)
        XCTAssertEqual(QuizReminder.plan(["r0": QuizReminderChoice()], in: try next(second), now: 0), [])
        let round = try XCTUnwrap(next(second).target)
        XCTAssertEqual(try moment(start - 3_600_000, second), .finished(results: "r0", next: round))
        XCTAssertEqual(try moment(start - 3_600_000, second, seen: "r0"), .open(round)) // registered for r0 only
    }

    /// Even if a server said more than it should, a right and a wrong answer look the same until the results.
    func testNothingTellsRightFromWrong() throws {
        func play(_ choice: String) throws -> QuizPlay {
            var play = QuizPlay()
            play.hear(question(0))
            _ = play.tap("a", now: 5000)
            for text in [#"{"type":"accepted","index":0,"choice":"a","correct":"\#(choice)","points":10}"#, #"{"type":"closed","index":0,"yourChoice":"a","until":23000,"correct":"\#(choice)","right":true}"#] {
                play.hear(try XCTUnwrap(QuizMessage.read(text)).message)
            }
            return play
        }
        XCTAssertEqual(try play("a"), try play("b"))
    }

    func testShuffleStays() {
        let first = QuizShuffle.order(options, device: "d", round: "r", index: 0)
        XCTAssertEqual(first, QuizShuffle.order(options.reversed(), device: "d", round: "r", index: 0))
        XCTAssertEqual(Set(first), Set(options))
        // Every option comes to every place about as often.
        var places = [Int](repeating: 0, count: 4)
        for index in 0..<2000 { places[QuizShuffle.order(options, device: "d", round: "r", index: index).firstIndex { $0.id == "a" }!] += 1 }
        XCTAssertTrue(places.allSatisfy { (400...600).contains($0) }, "\(places)")
    }

    // MARK: Reminders

    func testReminders() throws {
        let round = try XCTUnwrap(next(json()).target)
        var choice = QuizReminderChoice()
        XCTAssertEqual(QuizReminder.plan(choice, for: round, title: "Q", now: 0).map(\.time), [start - 10 * minute, start - minute])
        choice.hour = true
        XCTAssertEqual(QuizReminder.plan(choice, for: round, title: "Q", now: 0).map(\.kind), [.hour, .tenMinutes, .joining])
        XCTAssertEqual(QuizReminder.plan(choice, for: round, title: "Q", now: start - 5 * minute).map(\.kind), [.joining])
        XCTAssertEqual(QuizReminder.plan(choice, for: round, title: "Q", now: start), [])
        // Joining opens ten minutes before: one of the two is enough.
        var early = round
        early.joinOpensAt = start - 10 * minute
        XCTAssertEqual(QuizReminder.plan(QuizReminderChoice(), for: early, title: "Q", now: 0).map(\.kind), [.joining])
    }

    /// The quizzes the player is registered for, as the server lists them.
    private func entries(_ list: (id: String, start: Int64)...) -> String {
        let all = list.map { #"{"id":"\#($0.id)","title":"Quiz \#($0.id)","startsAt":\#($0.start),"joinOpensAt":\#($0.start - minute),"enrolled":false}"# }.joined(separator: ",")
        return #"{"name":"Bilal","email":"bilal@example.com","registered":\#(list.contains { $0.id == "r1" }),"enrolled":false,"followingRegistered":false,"rounds":[\#(all)]}"#
    }

    func testRemindersFollowTheQuizzes() throws {
        let day: Int64 = 86_400_000, chosen = ["r1": QuizReminderChoice(), "a": QuizReminderChoice(), "b": QuizReminderChoice(), "c": QuizReminderChoice()]
        func plan(_ text: String, _ chosen: [String: QuizReminderChoice]) throws -> [QuizReminder] { QuizReminder.plan(chosen, in: try next(text), now: start - day) }
        func ids(_ plan: [QuizReminder]) -> [String] { plan.map { "\($0.round) \($0.time)" } }

        // An earlier quiz (r1) planned later changes nothing for the later one.
        let earlier = json(me: entries(("a", start + 10 * day)))
        XCTAssertEqual(ids(try plan(earlier, ["a": QuizReminderChoice()])), ["a \(start + 10 * day - 10 * minute)", "a \(start + 10 * day - minute)"])
        XCTAssertEqual(try plan(earlier, ["a": QuizReminderChoice()]).map(\.title), ["Quiz a", "Quiz a"])
        // Moved.
        XCTAssertEqual(ids(try plan(json(me: entries(("a", start + 11 * day))), ["a": QuizReminderChoice()])).first, "a \(start + 11 * day - 10 * minute)")
        // The two soonest, whatever the order.
        let three = json(me: entries(("r1", start), ("a", start + day), ("b", start + 2 * day)))
        XCTAssertEqual(Set(try plan(three, chosen).map(\.round)), ["r1", "a"])
        XCTAssertEqual(Set(try plan(three, chosen).map(\.id)).count, 4)
        // Each has its own choice.
        var hour = QuizReminderChoice()
        (hour.hour, hour.tenMinutes, hour.joining, hour.sound) = (true, false, false, false)
        let own = try plan(three, ["r1": hour, "a": QuizReminderChoice()])
        XCTAssertEqual(own.map(\.kind), [.hour, .tenMinutes, .joining])
        XCTAssertEqual(own.map(\.sound), [false, true, true])
        // Over or removed, not chosen on this device, turned off.
        XCTAssertEqual(try plan(json(me: entries(), round: false), chosen), [])
        XCTAssertEqual(try plan(json(me: entries(("d", start))), chosen).map(\.round), ["r1", "r1"])
        XCTAssertEqual(try plan(three, [:]), [])
        XCTAssertEqual(try plan(json(on: false, me: entries(("a", start + day))), chosen), [])
    }

    /// An older server does not list the player's quizzes: what it says nothing about stays.
    func testAnswerWithoutTheListLeavesOtherReminders() throws {
        let chosen = ["r1": QuizReminderChoice(), "a": QuizReminderChoice()]
        XCTAssertEqual(QuizReminder.untold(chosen, in: try next(json(me: me(true)))), ["a"])
        XCTAssertEqual(QuizReminder.plan(chosen, in: try next(json(me: me(true))), now: 0).map(\.round), ["r1", "r1"])
        // With the list, with nobody known, or turned off, nothing is left to stay.
        XCTAssertEqual(QuizReminder.untold(chosen, in: try next(json(me: entries(("r1", start))))), [])
        XCTAssertEqual(QuizReminder.untold(chosen, in: try next(json())), [])
        XCTAssertEqual(QuizReminder.untold(chosen, in: try next(json(on: false, me: me(true)))), [])
    }

    /// Someone who only plays is in no list, and can still be reminded of the quiz on the card.
    func testReminderToJustPlay() throws {
        let one = ["r1": QuizReminderChoice()]
        XCTAssertEqual(QuizReminder.plan(one, in: try next(json()), now: 0).map(\.round), ["r1", "r1"])
        XCTAssertEqual(QuizReminder.plan(one, in: try next(json(state: "cancelled")), now: 0), [])
        XCTAssertEqual(QuizReminder.plan(one, in: try next(json(round: false)), now: 0), [])
    }

    /// An earlier quiz is planned: the one chosen just to play is not told of until that is over, and its reminders stay.
    func testReminderToJustPlayFollowsItsQuiz() throws {
        let hour: Int64 = 3_600_000
        func chosen(_ startsAt: Int64) -> [String: QuizReminderChoice] {
            ["x": QuizReminderChoice(play: .init(title: "Quiz x", startsAt: startsAt, joinOpensAt: startsAt - minute))]
        }
        func rounds(_ text: String, _ startsAt: Int64) throws -> [String] { QuizReminder.plan(chosen(startsAt), in: try next(text), now: 0).map(\.round) }
        XCTAssertEqual(try rounds(json(), start + hour), ["x", "x"])
        XCTAssertEqual(try QuizReminder.plan(chosen(start + hour), in: next(json()), now: 0).map(\.title), ["Quiz x", "Quiz x"])
        XCTAssertEqual(try rounds(json(me: me(true)), start + hour), ["x", "x"]) // registered for the earlier one only
        XCTAssertEqual(try rounds(json(), start - hour), []) // a later one is told of, so x is cancelled
        XCTAssertEqual(try rounds(json(round: false), start + hour), [])
        XCTAssertEqual(try rounds(json(on: false), start + hour), [])
        // Told of itself: its new time is kept, and once registered the server's list counts.
        let own = ["r1": QuizReminderChoice(play: .init(title: "Old", startsAt: 5, joinOpensAt: 4))]
        XCTAssertEqual(try QuizReminder.updated(own, by: next(json()))["r1"]?.play?.startsAt, start)
        XCTAssertNil(try QuizReminder.updated(own, by: next(json(me: entries(("r1", start)))))["r1"]?.play)
        XCTAssertEqual(try QuizReminder.plan(own, in: next(json(state: "cancelled")), now: 0), [])
        // Choices saved before are still read.
        XCTAssertNil(try JSONDecoder().decode(QuizReminderChoice.self, from: Data(#"{"hour":true,"tenMinutes":true,"joining":true,"sound":true}"#.utf8)).play)
    }

    /// Enrolled with a name only, that comes first on the page, and the way to just play is not offered again.
    @MainActor func testNameOnlyEnrollmentIsOnTop() {
        XCTAssertEqual(QuizChooseView.parts(isNamed: true), [.enrollment, .prize])
        XCTAssertEqual(QuizChooseView.parts(isNamed: false), [.heading, .prize, .justPlay])
    }

    /// A store that finds "Bilal" enrolled for `names`, with reminders for r1 and r2. What was saved before comes back after the test.
    @MainActor private func nameOnly(_ names: [String], token: String? = nil) throws -> () -> QuizStore {
        let defaults = UserDefaults.standard, keys = ["quiz.next", "quiz.name", "quiz.named", "quiz.reminded", "quiz.named.unsent"]
        let before = keys.map { ($0, defaults.object(forKey: $0)) }
        addTeardownBlock {
            for (key, value) in before { UserDefaults.standard.set(value, forKey: key) }
            let center = UNUserNotificationCenter.current()
            let ids = await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(QuizReminder.prefix) }
            center.removePendingNotificationRequests(withIdentifiers: ids)
        }
        func play(_ time: Int64) -> QuizReminderChoice { QuizReminderChoice(play: .init(title: "Daura Live Quiz", startsAt: time, joinOpensAt: time - minute)) }
        defaults.set(try JSONEncoder().encode(next(json())), forKey: "quiz.next")
        defaults.set("Bilal", forKey: "quiz.name")
        defaults.set(Dictionary(uniqueKeysWithValues: names.map { ($0, "Bilal") }), forKey: "quiz.named")
        defaults.set(try JSONEncoder().encode(["r1": play(start), "r2": play(start + 604_800_000)]), forKey: "quiz.reminded")
        // Not those of whoever uses the app on this simulator.
        return { QuizStore(secrets: QuizSecrets(token: token)) }
    }

    @MainActor func testDeletingANameOnlyEnrollment() async throws {
        let open = try nameOnly(["r1", "over"]), store = open()
        XCTAssertEqual(store.named["r1"], "Bilal")
        await store.deleteNameOnly(for: "r1")
        // Nothing answers in the tests, so the server hears of it later.
        XCTAssertEqual(UserDefaults.standard.dictionary(forKey: "quiz.named.unsent") as? [String: String], ["r1": ""])
        // The same after the app is opened again.
        for store in [store, open()] {
            XCTAssertEqual(store.named, [:])
            XCTAssertEqual(store.name, "")
            XCTAssertEqual(Set(store.reminded.keys), ["r2"])
        }
    }

    /// It is also the name of a confirmed email.
    @MainActor func testDeletingANameOnlyEnrollmentKeepsTheNameOfAnEmail() async throws {
        let store = try nameOnly(["r1"], token: "token")()
        await store.deleteNameOnly(for: "r1")
        XCTAssertEqual(store.named, [:])
        XCTAssertEqual(store.name, "Bilal")
    }

    @MainActor func testEnrollingWithANameOnlyWithoutAConnection() async throws {
        let store = try nameOnly([])(), round = QuizTarget(id: "r1", startsAt: start, joinOpensAt: start - minute, registerClosesAt: start - minute)
        try await store.enroll(name: "Omar", for: round)
        XCTAssertEqual(store.named, ["r1": "Omar"])
        XCTAssertEqual(UserDefaults.standard.dictionary(forKey: "quiz.named.unsent") as? [String: String], ["r1": "Omar"])
    }

    /// The enrollment for the other quiz is not touched, nor the name it needs.
    @MainActor func testDeletingOneOfTwoNameOnlyEnrollments() async throws {
        let store = try nameOnly(["r1", "r2"])()
        await store.deleteNameOnly(for: "r2")
        XCTAssertEqual(store.named, ["r1": "Bilal"])
        XCTAssertEqual(store.name, "Bilal")
        XCTAssertEqual(Set(store.reminded.keys), ["r1"])
    }

    @MainActor func testDeletingOnlyTheReminders() async throws {
        let open = try nameOnly(["r1"]), store = open()
        await store.stopReminders(for: "r1")
        for store in [store, open()] {
            XCTAssertEqual(store.named, ["r1": "Bilal"])
            XCTAssertEqual(store.name, "Bilal")
            XCTAssertEqual(Set(store.reminded.keys), ["r2"])
        }
    }

    /// Running and not joined, but registered for a later one: Details, not Register.
    func testRunningAndRegisteredForALaterOne() throws {
        let later = start + 5 * 86_400_000, text = json(me: entries(("a", later))).replacingOccurrences(of: #""following":{"id":"r2","startsAt":\#(start + 604_800_000)}"#, with: #""following":null"#)
        XCTAssertNil(try next(text).following)
        let a = QuizTarget(id: "a", startsAt: later, joinOpensAt: later - minute, registerClosesAt: later - minute)
        XCTAssertEqual(try moment(start + minute, text), .missed(next: a, registered: true))
        XCTAssertEqual(try moment(start - 3_600_000, text), .open(try XCTUnwrap(next(text).target)))
        XCTAssertEqual(try moment(start + 660_000, text, seen: "r1"), .registered(a, enrolled: false)) // over, before the server was asked again
    }

    func testAlsoRegistered() throws {
        let later = start + 5 * 86_400_000
        XCTAssertEqual(try next(json(me: entries(("a", later)))).alsoRegistered?.startsAt, later)
        XCTAssertNil(try next(json(me: entries(("r1", start), ("a", later)))).alsoRegistered) // registered for the one on the card
        XCTAssertNil(try next(json(me: entries())).alsoRegistered)
        XCTAssertNil(try next(json(me: me(false))).alsoRegistered)
        XCTAssertNil(try next(json()).alsoRegistered)
        XCTAssertEqual(try next(json(state: "cancelled", me: entries(("a", later)))).alsoRegistered?.id, "a")
        XCTAssertNil(try next(json(state: "cancelled", me: entries(("r2", later)))).alsoRegistered) // the card tells of it
    }

    func testReminderRequest() throws {
        let reminder = QuizReminder(round: "r1", sound: false, kind: .joining, time: 4_000_000_000_000, title: "Q", body: "B")
        let request = reminder.request()
        XCTAssertNil(request.content.sound)
        var loud = reminder
        loud.sound = true
        XCTAssertNotNil(loud.request().content.sound)
        let trigger = try XCTUnwrap(request.trigger as? UNCalendarNotificationTrigger)
        XCTAssertEqual(trigger.nextTriggerDate(), Date(timeIntervalSince1970: 4_000_000_000))
        // This device's clock is five minutes behind the server's.
        let shifted = try XCTUnwrap(reminder.request(skew: 300_000).trigger as? UNCalendarNotificationTrigger)
        XCTAssertEqual(shifted.nextTriggerDate(), Date(timeIntervalSince1970: 4_000_000_000 - 300))
    }

    /// iOS keeps the 64 soonest notifications: however many salah alerts there are, the quiz's fit too.
    func testSalahAlertsLeaveRoom() {
        let now = Date()
        let prayers = (0..<200).map { PrayerMoment(kind: .dhuhr, date: now.addingTimeInterval(Double($0 + 1) * 3600)) }
        XCTAssertLessThanOrEqual(SalahAlertPlan().alerts(for: prayers, after: now).count + QuizReminder.most, 64)
    }

    func testLink() {
        XCTAssertTrue(QuizLink.isLink(URL(string: "daura://quiz")!))
        XCTAssertFalse(QuizLink.isLink(URL(string: "daura://learn")!))
        XCTAssertFalse(QuizLink.isLink(URL(string: "https://quiz")!))
        XCTAssertEqual(QuizAPI.play(round: "r1")?.path(), "/v1/rounds/r1/play")
    }

    func testLessonOfAQuestion() {
        let topic = SalahBook.topics[20]
        XCTAssertEqual(QuizLesson(chapter: 1, lesson: topic.id)?.topic?.id, topic.id)
        XCTAssertEqual(QuizLesson(chapter: 4, lesson: "unknown")?.step, .chapter(4))
        XCTAssertNil(QuizLesson(chapter: nil, lesson: nil))
    }
}
