import Foundation

enum PrayerKind: String, CaseIterable, Identifiable {
    case fajr, sunrise, dhuhr, asr, maghrib, isha
    var id: String { rawValue }

    var title: String {
        switch self {
        case .fajr: "Fajr"
        case .sunrise: "Sunrise"
        case .dhuhr: "Dhuhr"
        case .asr: "Asr"
        case .maghrib: "Maghrib"
        case .isha: "Isha"
        }
    }

    var symbol: String {
        switch self {
        case .fajr: "sun.haze.fill"
        case .sunrise: "sunrise.fill"
        case .dhuhr: "sun.max.fill"
        case .asr: "sun.min.fill"
        case .maghrib: "sunset.fill"
        case .isha: "moon.stars.fill"
        }
    }

    var urdu: String {
        switch self {
        case .fajr: "فجر"
        case .sunrise: "طلوع آفتاب"
        case .dhuhr: "ظہر"
        case .asr: "عصر"
        case .maghrib: "مغرب"
        case .isha: "عشاء"
        }
    }

    var arabic: String {
        switch self {
        case .fajr: "الفجر"
        case .sunrise: "الشروق"
        case .dhuhr: "الظهر"
        case .asr: "العصر"
        case .maghrib: "المغرب"
        case .isha: "العشاء"
        }
    }
}

struct PrayerMoment: Identifiable {
    var kind: PrayerKind
    var date: Date
    var id: String { kind.rawValue }
}

/// Umm al-Qura: Fajr 18.5°, Asr shadow factor 1, Isha 90 minutes after Maghrib.
enum PrayerCalculator {
    static func times(latitude: Double, longitude: Double, on day: Date, timeZone: TimeZone = .current) -> [PrayerMoment] {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let parts = calendar.dateComponents([.year, .month, .day], from: day)
        let year = parts.year ?? 2026
        let month = parts.month ?? 1
        let date = parts.day ?? 1

        let tzHours = Double(timeZone.secondsFromGMT(for: day)) / 3600
        let jDate = julian(year, month, date) - longitude / (15 * 24)

        func clock(_ hours: Double) -> Date {
            let local = fixHour(hours + tzHours - longitude / 15)
            var comps = DateComponents()
            comps.year = year
            comps.month = month
            comps.day = date
            let whole = Int(local)
            let minutes = Int((local - Double(whole)) * 60)
            comps.hour = whole
            comps.minute = minutes
            comps.second = Int((((local - Double(whole)) * 60) - Double(minutes)) * 60)
            return calendar.date(from: comps) ?? day
        }

        let dhuhr = clock(midDay(jDate, 0))
        let sunriseHours = sunAngleTime(jDate, latitude: latitude, angle: 0.833, ccw: true)
        let fajrHours = sunAngleTime(jDate, latitude: latitude, angle: 18.5, ccw: true)
        let asrHours = asrTime(jDate, latitude: latitude, factor: 1)
        let maghribHours = sunAngleTime(jDate, latitude: latitude, angle: 0.833, ccw: false)
        let maghrib = clock(maghribHours)

        return [
            PrayerMoment(kind: .fajr, date: clock(fajrHours)),
            PrayerMoment(kind: .sunrise, date: clock(sunriseHours)),
            PrayerMoment(kind: .dhuhr, date: dhuhr),
            PrayerMoment(kind: .asr, date: clock(asrHours)),
            PrayerMoment(kind: .maghrib, date: maghrib),
            PrayerMoment(kind: .isha, date: maghrib.addingTimeInterval(90 * 60)),
        ]
    }

    static func next(after now: Date, latitude: Double, longitude: Double, timeZone: TimeZone = .current) -> PrayerMoment {
        around(now, latitude: latitude, longitude: longitude, timeZone: timeZone).first { $0.kind != .sunrise && $0.date > now }!
    }

    /// The times of yesterday, today and tomorrow in order. Maghrib and Isha can fall after midnight and still belong to the day before.
    static func around(_ now: Date, latitude: Double, longitude: Double, timeZone: TimeZone = .current) -> [PrayerMoment] {
        (-1...1).compactMap { Calendar.current.date(byAdding: .day, value: $0, to: now) }
            .flatMap { times(latitude: latitude, longitude: longitude, on: $0, timeZone: timeZone) }
            .sorted { $0.date < $1.date }
    }

    static func hijri(_ day: Date) -> String {
        let parts = hijriParts(day)
        return "\(hijriDay(day)) \(parts.year ?? 0) AH"
    }

    /// Without the year, such as "19 Rajab".
    static func hijriDay(_ day: Date) -> String {
        let months = ["Muharram", "Safar", "Rabi' al-Awwal", "Rabi' al-Thani", "Jumada al-Ula", "Jumada al-Akhirah", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qa'dah", "Dhu al-Hijjah"]
        let parts = hijriParts(day)
        return "\(parts.day ?? 0) \(months[max(0, (parts.month ?? 1) - 1)])"
    }

    /// The same in Urdu, such as "۱۹ رجب".
    static func hijriDayInUrdu(_ day: Date) -> String {
        let months = ["محرم", "صفر", "ربیع الاول", "ربیع الثانی", "جمادی الاولیٰ", "جمادی الثانیہ", "رجب", "شعبان", "رمضان", "شوال", "ذوالقعدہ", "ذوالحجہ"]
        let parts = hijriParts(day)
        let digits = Array("۰۱۲۳۴۵۶۷۸۹")
        let number = String(String(parts.day ?? 0).compactMap { $0.wholeNumberValue.map { digits[$0] } })
        return "\(number) \(months[max(0, (parts.month ?? 1) - 1)])"
    }

    private static func hijriParts(_ day: Date) -> DateComponents {
        var calendar = Calendar(identifier: .islamicUmmAlQura)
        calendar.locale = Locale(identifier: "en")
        return calendar.dateComponents([.day, .month, .year], from: day)
    }

    private static func julian(_ year: Int, _ month: Int, _ day: Int) -> Double {
        var y = year
        var m = month
        if m <= 2 { y -= 1; m += 12 }
        let a = floor(Double(y) / 100)
        let b = 2 - a + floor(a / 4)
        return floor(365.25 * Double(y + 4716)) + floor(30.6001 * Double(m + 1)) + Double(day) + b - 1524.5
    }

    private static func sun(_ jd: Double) -> (decl: Double, eqt: Double) {
        let d = jd - 2451545.0
        let g = fixAngle(357.529 + 0.98560028 * d)
        let q = fixAngle(280.459 + 0.98564736 * d)
        let l = fixAngle(q + 1.915 * sinDeg(g) + 0.020 * sinDeg(2 * g))
        let e = 23.439 - 0.00000036 * d
        let ra = fixHour(atan2Deg(cosDeg(e) * sinDeg(l), cosDeg(l)) / 15)
        let decl = asinDeg(sinDeg(e) * sinDeg(l))
        return (decl, q / 15 - ra)
    }

    /// Where the sun stands in the sky. The air bends its light a little near the horizon, which is left out.
    static func sunPlace(latitude: Double, longitude: Double, at now: Date) -> SunPlace {
        let days = now.timeIntervalSince1970 / 86_400
        let sun = sun(days + 2440587.5)
        // How far the earth has turned since the sun was due south or north, in degrees.
        let turned = ((days - floor(days)) * 24 + longitude / 15 - fixHour(12 - sun.eqt)) * 15
        let up = sinDeg(latitude) * sinDeg(sun.decl) + cosDeg(latitude) * cosDeg(sun.decl) * cosDeg(turned)
        let north = cosDeg(latitude) * sinDeg(sun.decl) - sinDeg(latitude) * cosDeg(sun.decl) * cosDeg(turned)
        return SunPlace(azimuth: fixAngle(atan2Deg(-cosDeg(sun.decl) * sinDeg(turned), north)), altitude: asinDeg(up))
    }

    private static func midDay(_ jDate: Double, _ time: Double) -> Double {
        let eqt = sun(jDate + time).eqt
        return fixHour(12 - eqt)
    }

    private static func sunAngleTime(_ jDate: Double, latitude: Double, angle: Double, ccw: Bool) -> Double {
        let decl = sun(jDate).decl
        let noon = midDay(jDate, 0)
        let t = (1.0 / 15.0) * acosDeg(
            (-sinDeg(angle) - sinDeg(decl) * sinDeg(latitude)) / (cosDeg(decl) * cosDeg(latitude))
        )
        return noon + (ccw ? -t : t)
    }

    private static func asrTime(_ jDate: Double, latitude: Double, factor: Double) -> Double {
        let decl = sun(jDate).decl
        let angle = -acotDeg(factor + tanDeg(abs(latitude - decl)))
        return sunAngleTime(jDate, latitude: latitude, angle: angle, ccw: false)
    }

    private static func fixAngle(_ a: Double) -> Double {
        var v = a.truncatingRemainder(dividingBy: 360)
        if v < 0 { v += 360 }
        return v
    }

    private static func fixHour(_ a: Double) -> Double {
        var v = a.truncatingRemainder(dividingBy: 24)
        if v < 0 { v += 24 }
        return v
    }

    private static func sinDeg(_ d: Double) -> Double { sin(d * .pi / 180) }
    private static func cosDeg(_ d: Double) -> Double { cos(d * .pi / 180) }
    private static func tanDeg(_ d: Double) -> Double { tan(d * .pi / 180) }
    private static func asinDeg(_ x: Double) -> Double { asin(min(1, max(-1, x))) * 180 / .pi }
    private static func acosDeg(_ x: Double) -> Double { acos(min(1, max(-1, x))) * 180 / .pi }
    private static func atan2Deg(_ y: Double, _ x: Double) -> Double { atan2(y, x) * 180 / .pi }
    private static func acotDeg(_ x: Double) -> Double { atan(1 / x) * 180 / .pi }
}

struct SunPlace: Equatable {
    /// Degrees clockwise from true north.
    var azimuth: Double
    /// Degrees above the horizon, below 0 at night.
    var altitude: Double
    /// High overhead it shows no direction, and at night there is none.
    var showsTheWay: Bool { altitude > 0 && altitude < 75 }
}

enum Geo {
    static let kaaba = (lat: 21.422487, lng: 39.826206)

    static func qibla(lat: Double, lng: Double) -> Double {
        let p1 = lat * .pi / 180
        let p2 = kaaba.lat * .pi / 180
        let dl = (kaaba.lng - lng) * .pi / 180
        let x = sin(dl) * cos(p2)
        let y = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (atan2(x, y) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
    }

    /// How far to turn from `heading` to `bearing`: -180 to 180, above 0 is to the right.
    static func turn(to bearing: Double, from heading: Double) -> Double {
        let turn = (bearing - heading + 540).truncatingRemainder(dividingBy: 360)
        return (turn < 0 ? turn + 360 : turn) - 180
    }

    /// Where to look for the sun when facing the Qibla: "ahead, 33° to the left".
    static func sunWords(qibla: Double, sun: SunPlace) -> String {
        let turn = Int(turn(to: sun.azimuth, from: qibla).rounded())
        let side = turn > 0 ? "right" : "left"
        return switch abs(turn) {
        case 0...7: "straight ahead"
        case 8...79: "ahead, \(abs(turn))° to the \(side)"
        case 80...100: "on your \(side)"
        case 101...172: "behind you, to the \(side)"
        default: "right behind you"
        }
    }

    static func distanceKm(_ lat1: Double, _ lng1: Double, _ lat2: Double, _ lng2: Double) -> Double {
        let p1 = lat1 * .pi / 180
        let p2 = lat2 * .pi / 180
        let dp = p2 - p1
        let dl = (lng2 - lng1) * .pi / 180
        let a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * 6371.0088 * asin(min(1, sqrt(a)))
    }
}

extension Date {
    var shortTime: String { formatted(date: .omitted, time: .shortened) }
}
