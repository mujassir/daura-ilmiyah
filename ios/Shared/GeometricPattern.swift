import SwiftUI

/// An eight-pointed star, the khatam, drawn as overlapping squares.
struct GeometricPattern: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        let center = CGPoint(x: rect.midX, y: rect.midY)
        for ring in stride(from: 0.35, through: 1.0, by: 0.22) {
            let side = min(rect.width, rect.height) * ring / sqrt(2)
            for angle in [0.0, .pi / 4] {
                var square = Path(CGRect(x: -side / 2, y: -side / 2, width: side, height: side))
                square = square.applying(CGAffineTransform(rotationAngle: angle))
                square = square.applying(CGAffineTransform(translationX: center.x, y: center.y))
                path.addPath(square)
            }
        }
        return path
    }
}
