import AVFoundation
import CryptoKit
import ImageIO
import SwiftUI

// What is behind the share cards (docs/share-preview.md): nine photos that come with the app, the user's own, and the moving backgrounds of videos.

struct SharePhoto: Codable, Identifiable, Hashable {
    enum Group: String, Codable {
        case sky, nature
        /// A clip that goes round, for videos only. What is drawn of it as a photo is its first picture.
        case moving
    }

    let id: String
    let name: String
    /// nil for the user's own.
    let group: Group?
    /// The photographer.
    let by: String
    /// How far down its subject is, in the vertical and the horizontal cut.
    let focus: [String: Double]
    /// The clips of a moving background that are fetched when they are chosen, by their cut. nil where they come with the app.
    var clips: [String: Clip]?

    struct Clip: Codable, Hashable {
        /// With its version, so that another clip has another name.
        let name: String
        let sha256: String
    }

    static let library: [SharePhoto] = {
        struct Record: Decodable { let photos: [SharePhoto] }
        guard let url = Bundle.main.url(forResource: "photos", withExtension: "json", subdirectory: "share-photos"), let data = try? Data(contentsOf: url) else { return [] }
        return (try? JSONDecoder().decode(Record.self, from: data).photos) ?? []
    }()

    /// The moving backgrounds.
    static let loops: [SharePhoto] = {
        struct Record: Decodable { let loops: [SharePhoto] }
        guard let url = Bundle.main.url(forResource: "loops", withExtension: "json", subdirectory: "share-loops"), let data = try? Data(contentsOf: url) else { return [] }
        return (try? JSONDecoder().decode(Record.self, from: data).loops) ?? []
    }()

    var isMoving: Bool { group == .moving }

    /// What is to be fetched for a space of this shape; nil where the clip comes with the app.
    func fetched(for size: CGSize) -> Clip? { clips?[cut(for: size)] }

    /// The clip, in the cut that suits a space of this shape. nil while it is not on this device.
    func clip(for size: CGSize) -> URL? {
        if let clip = fetched(for: size) { return ShareClips.kept(clip) }
        return Bundle.main.url(forResource: "\(id)-\(cut(for: size))", withExtension: "mp4", subdirectory: "share-loops")
    }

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
        if isMoving { return Bundle.main.url(forResource: "\(id)-\(cut)", withExtension: "jpg", subdirectory: "share-loops") }
        return group == nil ? Self.ownURL(id) : Bundle.main.url(forResource: "\(id)-\(cut)", withExtension: "heic", subdirectory: "share-photos")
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

    /// How bright each spot of a clip ever is, which was measured when it was made.
    private func brightest(for size: CGSize) -> UIImage? {
        Bundle.main.url(forResource: "\(id)-\(cut(for: size))-light", withExtension: "png", subdirectory: "share-loops").flatMap { UIImage(contentsOfFile: $0.path) }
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
        guard let picture = isMoving ? brightest(for: size) : picture(for: size), let image = picture.cgImage, let space = CGColorSpace(name: CGColorSpace.sRGB),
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

/// The clips of the moving backgrounds that do not come with the app. Each is fetched when it is chosen, and kept where the system may clear it.
@Observable @MainActor
final class ShareClips {
    static let shared = ShareClips()

    nonisolated private static let source = URL(string: "https://content.mujassir.com/share-loops")!
    nonisolated static let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("ShareLoops", isDirectory: true)
    nonisolated private static func place(of clip: SharePhoto.Clip) -> URL { folder.appendingPathComponent("\(clip.name).mp4") }

    /// The file, if it is here.
    nonisolated static func kept(_ clip: SharePhoto.Clip) -> URL? {
        let url = place(of: clip)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    /// 0...1 for each that is being fetched, by its name.
    private(set) var getting: [String: Double] = [:]
    /// Those that could not be fetched the last time.
    private(set) var failed: Set<String> = []
    @ObservationIgnored private var work: [String: Task<URL, Error>] = [:]

    /// How far the clips of a background are; nil while none is being fetched.
    func progress(of photo: SharePhoto) -> Double? { photo.clips?.values.compactMap { getting[$0.name] }.min() }

    /// Fetches it, unless it is here. Whoever asks while it is on its way waits for the same one.
    @discardableResult func get(_ clip: SharePhoto.Clip) async throws -> URL {
        if let url = Self.kept(clip) { return url }
        if let task = work[clip.name] { return try await task.value }
        failed.remove(clip.name)
        getting[clip.name] = 0
        let task = Task {
            defer { (work[clip.name], getting[clip.name]) = (nil, nil) }
            do {
                let loaded = try await Download.file(Self.source.appendingPathComponent("\(clip.name).mp4")) { value in
                    if self.getting[clip.name] != nil { self.getting[clip.name] = value }
                }
                return try await Task.detached { try Self.install(loaded, clip) }.value
            } catch {
                failed.insert(clip.name)
                throw error
            }
        }
        work[clip.name] = task
        return try await task.value
    }

    /// It only gets its name when it is whole.
    nonisolated private static func install(_ loaded: URL, _ clip: SharePhoto.Clip) throws -> URL {
        let files = FileManager.default
        defer { try? files.removeItem(at: loaded) }
        let sum = SHA256.hash(data: try Data(contentsOf: loaded, options: .mappedIfSafe)).map { String(format: "%02x", $0) }.joined()
        guard sum == clip.sha256 else { throw CocoaError(.fileReadCorruptFile) }
        try files.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = place(of: clip)
        try? files.removeItem(at: url)
        try files.moveItem(at: loaded, to: url)
        return url
    }
}

/// What is seen of a moving background.
enum ShareMotion {
    /// Its first picture.
    case still
    case playing
    /// Nothing: the clip is drawn behind the card.
    case clear
}

/// A photo that fills its space.
struct SharePhotoFill: View {
    let photo: SharePhoto
    let size: CGSize
    let subject: Double
    var blur = 0.0
    var motion = ShareMotion.still

    var body: some View {
        if photo.isMoving, motion == .clear {
            Color.clear.frame(width: size.width, height: size.height)
        } else if photo.isMoving {
            // Never blurred. The clip has the measures of its first picture, which shows until it plays.
            // It is drawn again when a clip has come.
            let _ = ShareClips.shared.getting.isEmpty
            SharePhotoStill(photo: photo, size: size, subject: subject, clip: motion == .playing ? photo.clip(for: size) : nil)
        } else {
            SharePhotoStill(photo: photo, size: size, subject: subject, blur: blur)
        }
    }
}

private struct SharePhotoStill: View {
    let photo: SharePhoto
    let size: CGSize
    let subject: Double
    var blur = 0.0
    var clip: URL?

    var body: some View {
        if let picture = photo.picture(for: size) {
            let place = photo.place(picture.size, in: size, subject: subject)
            let filled = Image(uiImage: picture).resizable().interpolation(.high)
                .overlay { if let clip { ShareLoopPlayer(url: clip) } }
                .frame(width: place.width, height: place.height)
                .offset(x: place.minX, y: place.minY)
                .frame(width: size.width, height: size.height, alignment: .topLeading)
            // A clip cannot play in a blurred view, even where it is not blurred at all.
            if blur > 0 { filled.blur(radius: blur, opaque: true).clipped() } else { filled.clipped() }
        } else {
            Palette.greenDeep.frame(width: size.width, height: size.height)
        }
    }
}

/// Plays a clip round and round. It has no sound, and leaves that of others alone.
private struct ShareLoopPlayer: UIViewRepresentable {
    let url: URL

    func makeUIView(context: Context) -> Screen { Screen() }
    func updateUIView(_ view: Screen, context: Context) { view.play(url) }
    static func dismantleUIView(_ view: Screen, coordinator: ()) { view.stop() }

    final class Screen: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        private var url: URL?
        private var player: AVQueuePlayer?
        private var looper: AVPlayerLooper?
        private var watch: NSObjectProtocol?

        func play(_ url: URL) {
            guard url != self.url else { return }
            stop()
            self.url = url
            let player = AVQueuePlayer()
            player.isMuted = true
            player.allowsExternalPlayback = false
            player.preventsDisplaySleepDuringVideoPlayback = false
            looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(url: url))
            (layer as? AVPlayerLayer)?.player = player
            (layer as? AVPlayerLayer)?.videoGravity = .resize
            self.player = player
            player.play()
            // It stops when the app is left.
            watch = NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.player?.play() }
            }
        }

        func stop() {
            player?.pause()
            looper?.disableLooping()
            (layer as? AVPlayerLayer)?.player = nil
            if let watch { NotificationCenter.default.removeObserver(watch) }
            (url, player, looper, watch) = (nil, nil, nil, nil)
        }
    }
}
