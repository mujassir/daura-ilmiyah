import Foundation

/// The hadith of the day: a short one of Learn's Hadith. Which ones, and in which order, is in tools/hadith.py.
struct DailyHadith: Equatable {
    /// Its id in Learn.
    var id: String
    var arabic: String
    var english: String
    var urdu: String
    /// With its grade: "Bukhari 1 · Sahih".
    var reference: String
    var urduReference: String

    /// The hadith for the calendar day `date` falls on in `timeZone`, so it changes at local midnight.
    static func on(_ date: Date, timeZone: TimeZone = .current) -> DailyHadith {
        all[dayNumber(date, timeZone: timeZone) % all.count]
    }

    static let all: [DailyHadith] = {
        guard let url = Bundle.main.url(forResource: "learn-hadith", withExtension: "json"),
              let data = try? Data(contentsOf: url), let book = try? JSONDecoder().decode(Book.self, from: data) else { return [first] }
        let byID = Dictionary(book.duas.map { ($0.id, $0) }) { one, _ in one }
        let found = book.daily.compactMap { byID[$0]?.short }
        return found.isEmpty ? [first] : found
    }()

    /// Should the file ever be missing, there is still one to show.
    private static let first = DailyHadith(id: "intentions", arabic: "إِنَّمَا الأَعْمَالُ بِالنِّيَّاتِ، وَإِنَّمَا لِكُلِّ امْرِئٍ مَا نَوَى",
                                           english: "Actions are only by intentions, and each person will have only what they intended.",
                                           urdu: "اعمال کا دارومدار نیتوں پر ہے، اور ہر شخص کو وہی ملے گا جس کی اس نے نیت کی۔",
                                           reference: "Bukhari 1 · Sahih", urduReference: "صحیح بخاری \u{2068}1\u{2069}")

    /// Only what is needed of learn-hadith.json; the app reads the rest as `DuaLibrary`.
    private struct Book: Decodable {
        struct Hadith: Decodable {
            struct Line: Decodable { var ar: String, en: String, ur: String }
            var id: String
            var lines: [Line]
            var source: [String]
            var sourceUr: [String]
            var grades: [[String]]
            var gradesUr: [[String]]

            var short: DailyHadith? {
                guard let line = lines.first, let source = source.first, let sourceUr = sourceUr.first else { return nil }
                // Hadith of Bukhari and Muslim are not graded one by one; in Urdu their books are named Sahih.
                let grade = grades.first?.last?.capitalized ?? "Sahih", gradeUr = gradesUr.first?.last.map { " · \($0)" } ?? ""
                let words = sourceUr.split(separator: " ")
                return DailyHadith(id: id, arabic: line.ar, english: line.en, urdu: line.ur, reference: "\(source) · \(grade)",
                                   urduReference: "\(words.dropLast().joined(separator: " ")) \u{2068}\(words.last ?? "")\u{2069}\(gradeUr)")
            }
        }
        var daily: [String]
        var duas: [Hadith]
    }
}
