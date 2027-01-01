import AVFoundation
import XCTest
@testable import Daura

/// Search on iPhone: the screens a question names, the subject being typed, and the language that was spoken.
final class AskTests: XCTestCase {
    private let screens: [(screen: AskScreen, title: String)] = [
        (.prayer, "Prayer Times"), (.tracker, "Prayer Tracker"), (.salah, "Learn Salah"), (.alert, "Salah Alert"), (.qibla, "Qibla"),
        (.tasbeeh, "Tasbeeh"), (.hadith, "Hadith"), (.settings, "Settings"),
    ]
    private func find(_ text: String, typing: Bool = true) -> [AskScreen.Match] { AskScreen.find(text, typing: typing, among: screens) }

    func testTypingFindsScreens() {
        XCTAssertEqual(find("pray").map(\.screen), [.prayer, .tracker, .salah, .alert])
        XCTAssertEqual(find("qib").map(\.screen), [.qibla])
        XCTAssertEqual(find("p"), [])
        XCTAssertEqual(find("where does the quran speak about patience"), [])
    }

    func testAnotherNameIsShown() {
        XCTAssertNil(find("tasb").first?.other)
        XCTAssertEqual(find("namaz").first?.screen, .salah)
        XCTAssertEqual(find("namaz").first?.other, "namaz")
    }

    func testOnlyAWholeNameOpensAScreenOnceAsked() {
        for name in ["prayer times", "Show me prayer times", "open the qibla", "نماز کے اوقات دکھائیں", "القبلة"] {
            XCTAssertTrue(find(name, typing: false).contains(where: \.isWhole), name)
        }
        for question in ["ayat about prayer", "Hadith about good character", "2:255", "والدین کے بارے میں آیات", "pray"] {
            XCTAssertEqual(find(question, typing: false), [], question)
        }
    }

    func testSubjects() {
        XCTAssertEqual(AskTopic.subject("pray"), "prayer")
        XCTAssertEqual(AskTopic.subject("ayat about pati"), "patience")
        XCTAssertEqual(AskTopic.subject("camels"), "camels")
        XCTAssertEqual(AskTopic.subject("open tasbeeh"), "tasbeeh")
        XCTAssertNil(AskTopic.subject("2:255"))
        XCTAssertNil(AskTopic.subject("والدین"))
        XCTAssertNil(AskTopic.subject("how should someone be kind to parents"))
    }

    /// The numbers are those Apple's recognisers gave for the same spoken questions.
    func testTheSurestLanguageIsChosen() {
        XCTAssertEqual(AskListener.best([.english: Heard(text: "Where does the Quran speak about parents?", confidence: 0.97),
                                         .arabic: Heard(text: "وير داز", confidence: 0.4)]), .english)
        XCTAssertEqual(AskListener.best([.english: Heard(text: "Validan ke barime ayat.", confidence: 0.35),
                                         .urdu: Heard(text: "والدین کے بارے میں آیات", confidence: 0.85)]), .urdu)
        XCTAssertEqual(AskListener.best([.english: Heard(text: "Yeah, the Han is sober.", confidence: 0.48),
                                         .arabic: Heard(text: "ايات عن الصبر", confidence: 0.8)]), .arabic)
        XCTAssertNil(AskListener.best([.english: Heard(text: " ", confidence: 0.9)]))
        // Only the Arabic one worked, and English was spoken.
        XCTAssertNil(AskListener.best([.arabic: Heard(text: "ميرسي لوكيشن", confidence: 0.35)]))
        // No network: no number, but the words are those of a question.
        XCTAssertEqual(AskListener.best([.arabic: Heard(text: "آيات عن الصبر")]), .arabic)
        XCTAssertNil(AskListener.best([:]))
    }

    /// Without a network Arabic comes without how sure it is.
    func testFamiliarWordsHelp() {
        XCTAssertEqual(AskListener.likeliest([.english: Heard(text: "Validan bari aat"), .urdu: Heard(text: "والدین کے بارے میں")]), .urdu)
        XCTAssertNil(AskListener.likeliest([.english: Heard(text: "Vidan")]))
    }

    /// What is said before the recognisers are ready reaches them, once each and in order.
    @MainActor func testSpeechBeforeTheEarsAreReadyIsKept() throws {
        final class FakeEar: AskEar {
            var onWords: (Heard) -> Void = { _ in }
            var lengths: [AVAudioFrameCount] = []
            func listen(to sound: AVAudioPCMBuffer) { lengths.append(sound.frameLength) }
            func finish() async -> Heard { Heard() }
            func cancel() {}
        }
        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: 16_000, channels: 1))
        let sound = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 100))
        let gate = SoundGate(), ears = [FakeEar(), FakeEar()]
        for length: AVAudioFrameCount in [10, 20] {
            // The microphone uses the same buffer again, so the gate has to keep a copy.
            sound.frameLength = length
            gate.hear(sound)
        }
        gate.open(to: ears)
        sound.frameLength = 30
        gate.hear(sound)
        for ear in ears { XCTAssertEqual(ear.lengths, [10, 20, 30]) }
    }

    func testRecentSearches() {
        let kept = "open tasbeeh\nAyat about patience\nTasbeeh\nHadith about good character\n2:255\ncamels"
        let list = AskRecent.list(kept, screens: screens)
        XCTAssertEqual(list.map(\.kind), [.screen(.tasbeeh), .ayat, .hadith, .ayat, .other])
        // Both ways the screen was asked for go together.
        XCTAssertEqual(list[0].removed(from: kept), "Ayat about patience\nHadith about good character\n2:255\ncamels")
        XCTAssertEqual(list[1].removed(from: kept), "open tasbeeh\nTasbeeh\nHadith about good character\n2:255\ncamels")
        XCTAssertEqual(AskRecent.list("", screens: screens), [])
    }

    func testRomanUrduInUrduLetters() {
        for (roman, urdu) in ["walidain ke bare mein ayat": "والدین کے بارے میں آیات", "Sabar ke baray mein hadees": "صبر کے بارے میں حدیث",
                              "namaz ke auqat": "نماز کے اوقات", "ghusal ka tareeqa": "غسل کا طریقہ", "sone ki dua": "سونے کی دعا",
                              "maut aur qabar": "موت اور قبر", "Ayat about patience": "صبر کے بارے میں آیات",
                              "Hadith about good character": "اچھے اخلاق کے بارے میں احادیث"] {
            XCTAssertEqual(AskRomanUrdu.urdu(roman), urdu, roman)
        }
        // English, Urdu already, numbers alone, and a word it does not know.
        for question in ["Where does the Qur'an speak about patience?", "prayer times", "what is the", "والدین کے بارے میں", "2:255", "xyzzy ke bare mein", ""] {
            XCTAssertNil(AskRomanUrdu.urdu(question), question)
        }
    }

    /// Apple's recogniser writes Urdu in Latin letters, in spellings of its own. The first two are from an iPhone.
    func testSpokenUrduIsWrittenInUrdu() {
        for (heard, urdu) in ["waledain ke bare mein ahadish": "والدین کے بارے میں احادیث", "waledain Kay barey main ahadish": "والدین کے بارے میں احادیث",
                              "namaaz kay okaat dikhao": "نماز کے اوقات دکھاؤ", "maa baap kay haqooq": "ماں باپ کے حقوق",
                              "jannat aur jahannum ka zikar": "جنت اور جہنم کا ذکر", "surah yaseen kholo": "سورہ یاسین کھولو",
                              "والدین کے بارے میں": "والدین کے بارے میں",
                              // Not known: as it was heard, and English is left alone.
                              "xyzzy kay barey main ayat": "xyzzy کے بارے میں آیات", "prayer times": "prayer times", "": ""] {
            XCTAssertEqual(AskRomanUrdu.heard(heard), urdu, heard)
        }
        XCTAssertEqual(AskListener.written(Heard(text: "sabar", confidence: 0.7), in: .urdu), Heard(text: "صبر", confidence: 0.7))
        XCTAssertEqual(AskListener.written(Heard(text: "sabar", confidence: 0.7), in: .english).text, "sabar")
        // In Auto, Urdu wins over what English made of the same words.
        let heard = ["waledain kay barey main ahadish": AskListener.Language.urdu, "Valley then K barry mean a hadith": .english]
        XCTAssertEqual(AskListener.best(heard.reduce(into: [:]) { $0[$1.value] = AskListener.written(Heard(text: $1.key, confidence: 0.5), in: $1.value) }), .urdu)
    }

    /// Everything Daura suggests in English has its Urdu.
    func testSuggestedTopicsHaveUrdu() {
        for topic in AskTopic.topics { XCTAssertNotNil(AskRomanUrdu.urdu("Ayat about \(topic)"), topic) }
    }

    func testScripts() {
        XCTAssertTrue(AskText.isUrdu("والدین کے بارے میں"))
        XCTAssertFalse(AskText.isUrdu("آيات عن الصبر"))
        XCTAssertTrue(AskText.isRightToLeft("آيات عن الصبر"))
        XCTAssertFalse(AskText.isRightToLeft("Ayat about patience"))
    }
}
