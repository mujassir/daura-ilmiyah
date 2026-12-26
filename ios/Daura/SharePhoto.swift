import ImageIO
import SwiftUI

// The photos behind the share cards (docs/share-preview.md): nine that come with the app, and the user's own.

struct SharePhoto: Codable, Identifiable, Hashable {
    enum Group: String, Codable { case sky, nature }

    let id: String
    let name: String
    /// nil for the user's own.
    let group: Group?
    /// The photographer.
    let by: String
    /// How far down its subject is, in the vertical and the horizontal cut.
    let focus: [String: Double]

    static let library: [SharePhoto] = {
        struct Record: Decodable { let photos: [SharePhoto] }
        guard let url = Bundle.main.url(forResource: "photos", withExtension: "json", subdirectory: "share-photos"), let data = try? Data(contentsOf: url) else { return [] }
        return (try? JSONDecoder().decode(Record.self, from: data).photos) ?? []
    }()

    /// The photo with this id. One of the user's own may have been removed.
    static func find(_ id: String) -> SharePhoto? {
        if id.hasPrefix(ownPrefix) {
            return FileManager.default.fileExists(atPath: ownURL(id).path) ? SharePhoto(id: id, name: "Your Photo", group: nil, by: "", focus: [:]) : nil
        }
        return library.first { $0.id == id }
    }

    // MARK: The picture

    private static let pictures: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 24
        return cache
    }()

    /// The cut that suits a space of this shape. The user's own has only one.
    private func cut(for size: CGSize) -> String { size.width > size.height * 1.2 ? "horizontal" : "vertical" }

    private func url(_ cut: String) -> URL? {
        group == nil ? Self.ownURL(id) : Bundle.main.url(forResource: "\(id)-\(cut)", withExtension: "heic", subdirectory: "share-photos")
    }

    func picture(for size: CGSize) -> UIImage? { picture(cut(for: size), pixels: 2160) }
    var thumbnail: UIImage? { picture("vertical", pixels: 300) }

    private func picture(_ cut: String, pixels: Int) -> UIImage? {
        let key = "\(id)-\(cut)-\(pixels)" as NSString
        if let kept = Self.pictures.object(forKey: key) { return kept }
        guard let url = url(cut), let source = CGImageSourceCreateWithURL(url as CFURL, nil), let picture = Self.small(source, pixels: pixels) else { return nil }
        Self.pictures.setObject(picture, forKey: key)
        return picture
    }

    private static func small(_ source: CGImageSource, pixels: Int) -> UIImage? {
        let options: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                                        kCGImageSourceThumbnailMaxPixelSize: pixels, kCGImageSourceShouldCacheImmediately: true]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary).map { UIImage(cgImage: $0) }
    }

    /// Where the picture goes to fill a space, with its subject about this far down.
    func place(_ picture: CGSize, in size: CGSize, subject: Double) -> CGRect {
        let fill = max(size.width / picture.width, size.height / picture.height)
        let width = picture.width * fill, height = picture.height * fill
        let top = min(max((focus[cut(for: size)] ?? 0.5) * height - subject * size.height, 0), height - size.height)
        return CGRect(x: (size.width - width) / 2, y: -top, width: width, height: height)
    }

    // MARK: The shade

    /// The brightest spot in each row of the photo as it is placed. The spots are small, for the crescent in the night sky.
    final class Light {
        fileprivate static let spot: CGFloat = 4
        private let rows: [SIMD3<Double>]
        fileprivate init(rows: [SIMD3<Double>]) { self.rows = rows }

        /// How dark the shade over these rows must be for the text on it to have a contrast of 4.5 to 1.
        func shade(from top: CGFloat, to bottom: CGFloat) -> Double {
            guard !rows.isEmpty else { return 0.7 }
            let first = min(max(Int(top / Self.spot), 0), rows.count - 1), last = min(max(Int((bottom / Self.spot).rounded(.up)), first + 1), rows.count)
            var shade = 0.0
            // The gold is the least bright of the text colours. 5 and not 4.5, as a spot may lie between two of these.
            let most = (Self.gold + 0.05) / 5 - 0.05
            for spot in rows[first..<last] { while shade < 0.9, Self.luminance(spot * (1 - shade)) > most { shade += 0.02 } }
            return shade
        }

        private static let gold: Double = {
            var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0
            UIColor(Palette.goldOnGreen).getRed(&red, green: &green, blue: &blue, alpha: nil)
            return luminance(SIMD3(Double(red), Double(green), Double(blue)))
        }()

        fileprivate static func luminance(_ color: SIMD3<Double>) -> Double {
            func linear(_ value: Double) -> Double { value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4) }
            return 0.2126 * linear(color.x) + 0.7152 * linear(color.y) + 0.0722 * linear(color.z)
        }
    }

    private static let lights = NSCache<NSString, Light>()

    func light(in size: CGSize, subject: Double) -> Light {
        let key = "\(id)-\(size.width)-\(size.height)-\(subject)" as NSString
        if let kept = Self.lights.object(forKey: key) { return kept }
        let light = measure(in: size, subject: subject)
        Self.lights.setObject(light, forKey: key)
        return light
    }

    private func measure(in size: CGSize, subject: Double) -> Light {
        let spot = Light.spot, columns = Int(size.width / spot), rows = Int(size.height / spot)
        guard let picture = picture(for: size), let image = picture.cgImage, let space = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(data: nil, width: columns, height: rows, bitsPerComponent: 8, bytesPerRow: columns * 4, space: space,
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return Light(rows: []) }
        let place = place(picture.size, in: size, subject: subject)
        context.interpolationQuality = .high
        // Its origin is at the foot.
        context.draw(image, in: CGRect(x: place.minX / spot, y: (size.height - place.maxY) / spot, width: place.width / spot, height: place.height / spot))
        guard let data = context.data?.assumingMemoryBound(to: UInt8.self) else { return Light(rows: []) }
        return Light(rows: (0..<rows).map { row in
            var brightest = SIMD3<Double>.zero, most = -1.0
            for column in 0..<columns {
                let at = (row * columns + column) * 4
                let color = SIMD3(Double(data[at]), Double(data[at + 1]), Double(data[at + 2])) / 255, luminance = Light.luminance(color)
                if luminance > most { (brightest, most) = (color, luminance) }
            }
            return brightest
        })
    }

    // MARK: The user's own

    private static let ownPrefix = "own-"
    private static var ownFolder: URL { URL.applicationSupportDirectory.appendingPathComponent("SharePhoto", isDirectory: true) }
    private static func ownURL(_ id: String) -> URL { ownFolder.appendingPathComponent("\(id).jpg") }

    /// The one kept from last time.
    static var own: SharePhoto? {
        let files = (try? FileManager.default.contentsOfDirectory(atPath: ownFolder.path)) ?? []
        return files.first { $0.hasPrefix(ownPrefix) }.flatMap { find(String($0.dropLast(4))) }
    }

    /// Keeps a small copy, in place of the one before. The original stays in Photos.
    nonisolated static func keep(_ data: Data) -> SharePhoto? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let small = small(source, pixels: 2160)?.jpegData(compressionQuality: 0.85) else { return nil }
        let id = ownPrefix + UUID().uuidString
        do {
            let before = (try? FileManager.default.contentsOfDirectory(at: ownFolder, includingPropertiesForKeys: nil)) ?? []
            try FileManager.default.createDirectory(at: ownFolder, withIntermediateDirectories: true)
            try small.write(to: ownURL(id), options: .atomic)
            for file in before { try? FileManager.default.removeItem(at: file) }
        } catch { return nil }
        return find(id)
    }

    static func removeOwn() { try? FileManager.default.removeItem(at: ownFolder) }
}

/// A photo that fills its space.
struct SharePhotoFill: View {
    let photo: SharePhoto
    let size: CGSize
    let subject: Double
    var blur = 0.0

    var body: some View {
        if let picture = photo.picture(for: size) {
            let place = photo.place(picture.size, in: size, subject: subject)
            Image(uiImage: picture).resizable().interpolation(.high)
                .frame(width: place.width, height: place.height)
                .offset(x: place.minX, y: place.minY)
                .frame(width: size.width, height: size.height, alignment: .topLeading)
                .blur(radius: blur, opaque: true)
                .clipped()
        } else {
            Palette.greenDeep.frame(width: size.width, height: size.height)
        }
    }
}
