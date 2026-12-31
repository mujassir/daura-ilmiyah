import XCTest
@testable import Daura

/// The dial of the Qibla screen: where the sun is, and the map of the world around a place. The Android app has the same tests.
final class QiblaTests: XCTestCase {
    /// Against the Python library astral.
    func testWhereTheSunIs() {
        func check(_ latitude: Double, _ longitude: Double, _ at: String, _ azimuth: Double, _ altitude: Double) {
            let sun = PrayerCalculator.sunPlace(latitude: latitude, longitude: longitude, at: ISO8601DateFormatter().date(from: at)!)
            XCTAssertEqual(sun.azimuth, azimuth, accuracy: 0.05, at)
            XCTAssertEqual(sun.altitude, altitude, accuracy: 0.05, at)
        }
        check(31.52, 74.36, "2026-12-31T10:20:00Z", 226.63, 18.27)
        check(51.5074, -0.1278, "2026-06-21T09:00:00Z", 111.27, 45.32)
        check(40.7128, -74.006, "2026-03-20T20:00:00Z", 236.18, 33.01)
        check(-6.2088, 106.8456, "2026-12-22T03:00:00Z", 125.75, 58.24)
        check(59.9139, 10.7522, "2026-06-21T20:00:00Z", 315.51, 2.68)
        check(-36.8485, 174.7633, "2026-09-01T22:00:00Z", 43.73, 34.32)
        check(24.8607, 67.0011, "2026-06-21T19:00:00Z", 349.68, -41.01)
    }

    func testTheWordsForTheSun() {
        func words(_ azimuth: Double) -> String { Geo.sunWords(qibla: 260, sun: SunPlace(azimuth: azimuth, altitude: 20)) }
        XCTAssertEqual(words(227), "ahead, 33° to the left")
        XCTAssertEqual(words(300), "ahead, 40° to the right")
        XCTAssertEqual(words(255), "straight ahead")
        XCTAssertEqual(words(170), "on your left")
        XCTAssertEqual(words(350), "on your right")
        XCTAssertEqual(words(130), "behind you, to the left")
        XCTAssertEqual(words(30), "behind you, to the right")
        XCTAssertEqual(words(80), "right behind you")
        XCTAssertFalse(SunPlace(azimuth: 200, altitude: -1).showsTheWay)
        XCTAssertFalse(SunPlace(azimuth: 200, altitude: 80).showsTheWay)
    }

    func testTheTurn() {
        XCTAssertEqual(Geo.turn(to: 260, from: 200), 60, accuracy: 0.001)
        XCTAssertEqual(Geo.turn(to: 10, from: 350), 20, accuracy: 0.001)
        XCTAssertEqual(Geo.turn(to: 350, from: 10), -20, accuracy: 0.001)
        // The dial's heading goes on past 360 and below 0.
        XCTAssertEqual(Geo.turn(to: 10, from: 1070), 20, accuracy: 0.001)
        XCTAssertEqual(Geo.turn(to: 10, from: -730), 20, accuracy: 0.001)
    }

    /// Points all over the dial are land where they are land on the earth. Some of these places have land on the far side.
    func testLandAndSeaAreWhereTheyAre() {
        for (name, latitude, longitude) in [("Lahore", 31.52, 74.36), ("New York", 40.71, -74.01), ("Santiago", -33.45, -70.67), ("Auckland", -36.85, 174.76), ("Madrid", 40.42, -3.7)] {
            let map = QiblaMap(land: QiblaMap.land, latitude: latitude, longitude: longitude)
            let drawn = map.path.cgPath
            let edge = Geo.distanceKm(latitude, longitude, Geo.kaaba.lat, Geo.kaaba.lng) / map.kaaba / 6371.0088
            let from = latitude * .pi / 180, points = 600
            let wrong = (0..<points).count { number in
                let way = Double(number) * 2.399963, away = sqrt(Double(number) / Double(points)) * 0.985
                let lat = asin(sin(from) * cos(away * edge) + cos(from) * sin(away * edge) * cos(way))
                let lng = longitude + atan2(sin(way) * sin(away * edge) * cos(from), cos(away * edge) - sin(from) * sin(lat)) * 180 / .pi
                let real = QiblaMap.land.count { QiblaMap.contains($0, longitude: lng * 100, latitude: lat * 18_000 / .pi) } % 2 == 1
                // Not `Path.contains`: it is wrong where the map is inside out, though the path is drawn right.
                return drawn.contains(CGPoint(x: away * sin(way), y: -away * cos(way)), using: .evenOdd) != real
            }
            XCTAssertLessThan(wrong, points / 60, name)
        }
    }

    func testInMakkah() {
        let map = QiblaMap(land: QiblaMap.land, latitude: Geo.kaaba.lat, longitude: Geo.kaaba.lng)
        XCTAssertEqual(map.kaaba, 0, accuracy: 0.01)
        XCTAssertFalse(map.outlines.isEmpty)
    }
}
