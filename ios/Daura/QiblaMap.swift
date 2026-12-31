import SwiftUI

/// The world around a place, for the dial of the Qibla screen, with north up. It is drawn so that every straight line
/// from the middle is a true direction (azimuthal equidistant), so the line to the Kaaba is the Qibla. The same is in the
/// Android app (QiblaMap.kt).
struct QiblaMap {
    /// Outlines of land and lakes: 0, 0 is the place, and the edge of the dial is at 1. They are filled by the even-odd rule.
    var outlines: [[CGPoint]]
    /// The far side of the earth is land, so what is outside the outlines is land too: a circle of `reach` is one more outline.
    var isInsideOut: Bool
    /// Outside everything that is drawn.
    var reach: Double
    /// How far from the middle the Kaaba is.
    var kaaba: Double
    /// All of it, ready to fill.
    private(set) var path = Path()

    /// The Kaaba is about here between the middle and the edge, clear of the prayer mat.
    private static let place = 0.65
    private static let radius = 6371.0088
    private static let half = Double.pi * radius

    /// `land`: qibla-land.json, outlines of `lng, lat, lng, lat…` in hundredths of a degree.
    init(land: [[Int]], latitude: Double, longitude: Double) {
        let distance = Geo.distanceKm(latitude, longitude, Geo.kaaba.lat, Geo.kaaba.lng)
        // Near Makkah the outlines are too rough to come closer.
        let edge = min(max(distance / Self.place, 1_500), 19_000)
        let from = latitude * .pi / 180
        // The point opposite on the earth is the whole rim of the map.
        let far = (lng: (longitude > 0 ? longitude - 180 : longitude + 180) * 100, lat: -latitude * 100)
        var isInsideOut = false
        outlines = land.map { ring in
            if Self.contains(ring, longitude: far.lng, latitude: far.lat) { isInsideOut.toggle() }
            var points: [CGPoint] = []
            var lastWay = 0.0, lastAway = 0.0
            func add(_ way: Double, _ away: Double) {
                let x = away / edge * sin(way), y = -away / edge * cos(way)
                // Fewer points where they can't be seen.
                let step = away > edge * 1.6 ? 0.2 : 0.006
                if let kept = points.last, hypot(x - Double(kept.x), y - Double(kept.y)) < step { return }
                points.append(CGPoint(x: x, y: y))
            }
            for index in stride(from: 0, through: ring.count, by: 2) {
                // To the first point again at the end, so that the last side is drawn as the others are.
                let at = index % ring.count
                let lat = Double(ring[at + 1]) / 100 * .pi / 180
                let across = (Double(ring[at]) / 100 - longitude) * .pi / 180
                let north = cos(from) * sin(lat) - sin(from) * cos(lat) * cos(across)
                let away = Self.radius * acos(min(1, max(-1, sin(from) * sin(lat) + cos(from) * cos(lat) * cos(across))))
                let way = atan2(sin(across) * cos(lat), north)
                // Around the far side a short coast goes a long way round the rim, and must not cut across the map.
                let turn = (way - lastWay).remainder(dividingBy: 2 * .pi)
                if index > 0, away > Self.half / 2, lastAway > Self.half / 2, abs(turn) > 0.2 {
                    let parts = (abs(turn) / 0.2).rounded(.up)
                    for part in stride(from: 1, to: parts, by: 1) {
                        add(lastWay + turn * part / parts, lastAway + (away - lastAway) * part / parts)
                    }
                }
                add(way, away)
                (lastWay, lastAway) = (way, away)
            }
            return points
        }
        .filter { $0.count >= 3 }
        self.isInsideOut = isInsideOut
        reach = Self.half / edge * 1.02
        kaaba = distance / edge
        path = Path { path in
            for outline in outlines { path.addLines(outline); path.closeSubpath() }
            if isInsideOut { path.addEllipse(in: CGRect(x: -reach, y: -reach, width: reach * 2, height: reach * 2)) }
        }
    }

    /// Whether a point is inside an outline, both in hundredths of a degree. It counts the sides that are due north of the
    /// point, up to the North Pole, which is sea. So an outline can go over the 180th meridian or around the South Pole.
    static func contains(_ ring: [Int], longitude: Double, latitude: Double) -> Bool {
        var inside = false
        var before = ring.count - 2
        for at in stride(from: 0, to: ring.count, by: 2) {
            let start = (Double(ring[before]) - longitude).remainder(dividingBy: 36_000)
            let across = Double(ring[at] - ring[before]).remainder(dividingBy: 36_000)
            if (start > 0) != (start + across > 0) {
                let crossing = Double(ring[before + 1]) - start / across * Double(ring[at + 1] - ring[before + 1])
                if crossing > latitude { inside.toggle() }
            }
            before = at
        }
        return inside
    }
}

extension QiblaMap {
    static let land: [[Int]] = Bundle.main.decode("qibla-land.json")
}
