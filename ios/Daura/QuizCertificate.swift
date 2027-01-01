import CoreText
import SwiftUI

// Certificates of the quiz and of its course: what they say, how they are drawn, and the pages they are on.
// The server decides who gets which one (web-admin/src/certificates.ts). The picture under the words is the same there and on Android.

struct QuizCertificate: Codable, Hashable, Identifiable {
    enum Kind: String, Codable { case course, both, quiz }

    var roundId: String
    var title: String
    var kind: Kind
    /// "1", "2" or "3" for a winner, "top5" or "top10"; nothing on one for the course alone.
    var result: String?
    /// "waiting" until an admin has approved a winner, then "ready".
    var state: String
    var name: String
    /// The name can no longer be changed here.
    var nameFixed: Bool
    var course: String
    var instructor: String?
    /// Like 2027-01-29.
    var quizDate: String?

    var id: String { roundId }
    var isReady: Bool { state == "ready" }
    /// The gold, silver or bronze seal.
    var seal: String? { result.flatMap { ["1", "2", "3"].contains($0) ? "seal\($0)" : nil } }

    var resultText: String? { result.map { ["1": "1st place", "2": "2nd place", "3": "3rd place", "top5": "Top 5", "top10": "Top 10"][$0] ?? $0 } }
    /// 29 January 2027
    var day: String? {
        guard let quizDate else { return nil }
        let read = DateFormatter()
        (read.locale, read.timeZone, read.dateFormat) = (Locale(identifier: "en_US_POSIX"), .gmt, "yyyy-MM-dd")
        guard let date = read.date(from: quizDate) else { return quizDate }
        read.dateFormat = "d MMMM yyyy"
        return read.string(from: date)
    }

    /// "Sifat Salat an-Nabi ﷺ Course" is a course on "Sifat Salat an-Nabi ﷺ".
    var topic: String { course.replacing(/\s+course$/.ignoresCase(), with: "") }

    /// The words under the name. A part in ** is bold.
    var sentence: [String] {
        switch kind {
        case .course: ["has successfully completed the", "**\(course)**."]
        case .both: ["has completed the **\(course)**", "and passed its quiz on **\(day ?? "")**."]
        case .quiz: ["has passed the quiz on **\(topic)**."]
        }
    }

    var heading: String { kind == .quiz ? "Quiz Certificate" : "Certificate of Completion" }

    /// All of it, for VoiceOver.
    var spoken: String {
        var words = "\(heading). \(course). This is to certify that \(name) \(sentence.joined(separator: " ").replacing("**", with: ""))"
        if let resultText { words += " Result: \(resultText)." }
        if let instructor { words += " \(instructor), Course Instructor." } else if let day, kind == .quiz { words += " Quiz date: \(day)." }
        return words
    }

    /// Certificate Sifat Salat an-Nabi Bilal
    var fileName: String {
        ["Certificate", topic.replacing("ﷺ", with: "").trimmingCharacters(in: .whitespaces), name].joined(separator: " ")
            .components(separatedBy: CharacterSet(charactersIn: "/:\\").union(.newlines)).joined(separator: "-")
    }
}

/// `GET /v1/certificates`
struct QuizCertificates: Decodable { var certificates: [QuizCertificate] }
/// `POST /v1/certificates/{round}/name`
struct QuizCertificateNamed: Decodable { var certificate: QuizCertificate? }
/// `POST /v1/signin`
struct QuizSignedIn: Decodable { var token: String; var name: String; var email: String }

/// The certificates this device has seen. They stay without a connection, also after the server has deleted those of people who just played.
struct QuizCertificateShelf: Codable, Equatable {
    struct Kept: Codable, Equatable {
        var certificate: QuizCertificate
        /// Of the confirmed email. The others are of someone who just played on this device.
        var isOfEmail: Bool
    }
    private(set) var kept: [Kept] = []

    var all: [QuizCertificate] { kept.map(\.certificate) }
    func of(_ round: String) -> QuizCertificate? { kept.first { $0.certificate.roundId == round }?.certificate }

    /// What the server says about one round now: with nothing, it was taken back.
    mutating func set(_ certificate: QuizCertificate?, for round: String, isOfEmail: Bool) {
        let index = kept.firstIndex { $0.certificate.roundId == round }
        switch (index, certificate) {
        case (let index?, let certificate?): kept[index] = Kept(certificate: certificate, isOfEmail: isOfEmail)
        case (let index?, nil): kept.remove(at: index)
        case (nil, let certificate?): kept.insert(Kept(certificate: certificate, isOfEmail: isOfEmail), at: 0)
        case (nil, nil): break
        }
    }

    /// All of the confirmed email, the latest first.
    mutating func set(ofEmail list: [QuizCertificate]) {
        let rounds = Set(list.map(\.roundId))
        kept = list.map { Kept(certificate: $0, isOfEmail: true) } + kept.filter { !$0.isOfEmail && !rounds.contains($0.certificate.roundId) }
    }

    mutating func removeOfEmail() { kept.removeAll(where: \.isOfEmail) }
}

// MARK: - Drawing

/// Draws a certificate, on an A4 page or as a picture. All places are those of the drawing it was approved as, 1123 by 794.
@MainActor
struct QuizCertificateDrawing {
    static let size = CGSize(width: 1123, height: 794)
    private static let green = UIColor(red: 7 / 255, green: 81 / 255, blue: 78 / 255, alpha: 1)

    var certificate: QuizCertificate

    static func picture(_ name: String) -> UIImage? {
        Bundle.main.path(forResource: name, ofType: "png", inDirectory: "certificate").flatMap(UIImage.init(contentsOfFile:))
    }

    func draw() {
        let one = certificate
        Self.picture(one.kind.rawValue)?.draw(in: CGRect(origin: .zero, size: Self.size))
        if let seal = one.seal { Self.picture(seal)?.draw(in: CGRect(x: 922, y: 138, width: 140, height: 186)) }
        write("**\(one.course)**", 561.5, 203, 36, width: 540, .white)
        write(one.name, 622, 425, 31, width: 590, weight: .semibold)
        let (size, places): (CGFloat, [CGFloat]) = one.kind == .course ? (27, [538, 579]) : one.kind == .both ? (25, [500, 541]) : (27, [516])
        for (line, y) in zip(one.sentence, places) { write(line, 561.5, y, size, width: 900) }
        if let result = one.resultText { write(result, 622, one.kind == .both ? 615 : 608, 26, width: 200, weight: .semibold) }
        if let instructor = one.instructor { write("**\(instructor)**", 561.5, 699, 25, width: 320) } else if let day = one.day { write("Quiz date  **\(day)**", 561.5, 690, 18, width: 400) }
    }

    /// One line, with its middle at x and y. A long one gets smaller letters.
    private func write(_ text: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, width: CGFloat, _ colour: UIColor = green, weight: UIFont.Weight = .regular) {
        var size = size
        var line = Self.line(text, size, colour, weight)
        let wide = line.size().width
        if wide > width {
            size *= width / wide
            line = Self.line(text, size, colour, weight)
        }
        // Without options this is drawn from its baseline, and the letters stand in the middle.
        line.draw(with: CGRect(x: x - line.size().width / 2, y: y + size * 0.34, width: 0, height: 0), options: [], context: nil)
    }

    static func line(_ text: String, _ size: CGFloat, _ colour: UIColor, _ weight: UIFont.Weight) -> NSAttributedString {
        let line = NSMutableAttributedString()
        for (index, part) in text.components(separatedBy: "**").enumerated() {
            let plain = UIFont.systemFont(ofSize: size, weight: index % 2 == 1 ? .bold : weight)
            // With the serif font, Arabic letters come in a slanting one that stands too high for its box.
            let isArabic = part.replacing("ﷺ", with: "").unicodeScalars.contains { (0x0600...0x06FF).contains($0.value) }
            let font = isArabic ? plain : plain.fontDescriptor.withDesign(.serif).map { UIFont(descriptor: $0, size: size) } ?? plain
            let attributes: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: colour]
            for (index, piece) in part.components(separatedBy: "ﷺ").enumerated() {
                // The sign is a picture: fonts draw it at very different sizes.
                if index > 0, let sign = picture(colour == .white ? "saw-white" : "saw") {
                    let attachment = NSTextAttachment(image: sign)
                    attachment.bounds = CGRect(x: 0, y: -0.147 * size, width: 1.058 * size, height: 0.965 * size)
                    line.append(NSAttributedString(attachment: attachment))
                }
                line.append(NSAttributedString(string: piece, attributes: attributes))
            }
        }
        return line
    }

    func image() -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (2, true)
        return UIGraphicsImageRenderer(size: Self.size, format: format).image { _ in draw() }
    }

    /// One A4 page, lying.
    func pdf() -> Data {
        let page = CGRect(x: 0, y: 0, width: 841.89, height: 595.28), format = UIGraphicsPDFRendererFormat()
        format.documentInfo = [kCGPDFContextTitle as String: certificate.fileName, kCGPDFContextCreator as String: "Daura"]
        return UIGraphicsPDFRenderer(bounds: page, format: format).pdfData { context in
            context.beginPage()
            context.cgContext.scaleBy(x: page.width / Self.size.width, y: page.height / Self.size.height)
            draw()
        }
    }

    func file() throws -> URL {
        let url = FileManager.default.temporaryDirectory.appending(path: "\(certificate.fileName).pdf")
        try pdf().write(to: url, options: .atomic)
        return url
    }
}

struct QuizCertificatePicture: View {
    var certificate: QuizCertificate
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Palette.line.opacity(0.4)
            if let image { Image(uiImage: image).resizable() }
        }
        .aspectRatio(QuizCertificateDrawing.size, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 8))
        .accessibilityElement()
        .accessibilityLabel(certificate.spoken)
        .accessibilityAddTraits(.isImage)
        .task(id: certificate) { image = QuizCertificateDrawing(certificate: certificate).image() }
    }
}

// MARK: - Pages

/// On the results: the certificate of this quiz, or that it waits.
struct QuizCertificateCard: View {
    var certificate: QuizCertificate
    @State private var file: URL?
    @State private var error: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            NavigationLink(value: QuizStep.certificate(certificate.roundId)) {
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        Text("Your certificate").font(.headline).foregroundStyle(Palette.ink)
                        Spacer()
                        Chevron()
                    }
                    if certificate.isReady { QuizCertificatePicture(certificate: certificate) } else {
                        Label("Waiting for approval", systemImage: "clock").font(.headline).foregroundStyle(Palette.goldDeep)
                        if !certificate.nameFixed { Text("You can check your name meanwhile.").font(.subheadline).foregroundStyle(Palette.muted).multilineTextAlignment(.leading) }
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if certificate.isReady {
                // The name is confirmed first: it is on what is shared.
                if certificate.nameFixed {
                    Button(action: share) { label("Share certificate", "square.and.arrow.up") }.buttonStyle(.plain)
                } else {
                    NavigationLink(value: QuizStep.certificate(certificate.roundId)) { label("Check name and share", "rosette") }.buttonStyle(.plain)
                }
            }
            QuizErrorText(text: error)
        }
        .card()
        .sheet(isPresented: Binding { file != nil } set: { if !$0 { file = nil } }) { if let file { ShareSheet(items: [file]).ignoresSafeArea() } }
    }

    private func label(_ title: String, _ symbol: String) -> some View {
        Label(title, systemImage: symbol).font(.headline).foregroundStyle(Palette.greenDeep)
            .frame(maxWidth: .infinity, minHeight: 50).background(Palette.goldOnGreen, in: Capsule()).contentShape(Capsule())
    }

    private func share() {
        error = nil
        do { file = try QuizCertificateDrawing(certificate: certificate).file() } catch { self.error = "The PDF could not be made. Try again." }
    }
}

struct QuizCertificateView: View {
    var round: String
    @State private var store = QuizStore.shared
    @State private var name = ""
    @State private var isBusy = false
    @State private var error: String?
    @State private var file: URL?

    var body: some View {
        let certificate = store.certificates.of(round)
        QuizPage(title: "Certificate") {
            if var shown = certificate {
                // As it would look with the name being typed.
                let _ = { if !shown.nameFixed, !trimmed.isEmpty { shown.name = trimmed } }()
                QuizCertificatePicture(certificate: shown)
                if !shown.isReady {
                    VStack(alignment: .leading, spacing: 6) {
                        Label("Waiting for approval", systemImage: "clock").font(.headline).foregroundStyle(Palette.goldDeep)
                        Text("The certificates for 1st, 2nd and 3rd place are approved by an admin first. Come back here later to save yours.").font(.subheadline).foregroundStyle(Palette.muted)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .card()
                }
                if !shown.nameFixed { nameCard } else if shown.isReady {
                    Text("Is something not right? Ask the organiser.").font(.footnote).foregroundStyle(Palette.muted).padding(.horizontal, 4)
                }
                QuizErrorText(text: error)
            } else {
                Text("This certificate is no longer here.").foregroundStyle(Palette.muted)
            }
        } foot: {
            if let certificate {
                if !certificate.nameFixed {
                    QuizButton("Confirm my name", isBusy: isBusy) { Task { await confirm() } }.disabled(trimmed.isEmpty || trimmed.count > QuizCertificateView.longest)
                } else if certificate.isReady {
                    QuizButton("Share PDF", isBusy: isBusy) { share(certificate) }
                }
            }
        }
        .onAppear { if name.isEmpty { name = certificate?.name ?? "" } }
        .task { await store.refreshCertificates() }
        .sheet(isPresented: Binding { file != nil } set: { if !$0 { file = nil } }) { if let file { ShareSheet(items: [file]).ignoresSafeArea() } }
    }

    static let longest = 40
    private var trimmed: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    private var nameCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Check your name").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).accessibilityHidden(true)
            TextField("Your full name", text: $name)
                .quizField()
                .textContentType(.name).textInputAutocapitalization(.words).autocorrectionDisabled()
                .submitLabel(.done)
                .accessibilityLabel("Your full name")
            Text(trimmed.count > Self.longest ? "A name can have up to \(Self.longest) characters." : "Write it as it should be on the certificate. After you confirm it, you cannot change it.")
                .font(.footnote).foregroundStyle(trimmed.count > Self.longest ? QuizLook.red : Palette.muted)
        }
        .card()
    }

    private func confirm() async {
        (isBusy, error) = (true, nil)
        do { try await store.confirm(name: trimmed, onCertificateOf: round) } catch { self.error = error.localizedDescription }
        isBusy = false
    }

    private func share(_ certificate: QuizCertificate) {
        error = nil
        do { file = try QuizCertificateDrawing(certificate: certificate).file() } catch { self.error = "The PDF could not be made. Try again." }
    }
}

/// The way to the quizzes and certificates of an email, without enrolling.
struct QuizConfirmEmail: View {
    /// Nothing is shown above it.
    var isFirst: Bool
    @State private var store = QuizStore.shared
    @State private var email = QuizStore.shared.email
    @State private var code = ""
    @State private var sentTo: String?
    @State private var isBusy = false
    @State private var error: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(isFirst ? "Find your quizzes" : "Quizzes for an email").font(.headline).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            Text(sentTo.map { "We sent a 6-digit code to \($0). It works for 10 minutes." } ?? "Confirm the email you gave for the course or the quiz to see its quizzes and certificates. Quizzes you played with a name only are here without it, on the device you played on.")
                .font(.subheadline).foregroundStyle(Palette.muted)
            if sentTo == nil {
                TextField("name@example.com", text: $email)
                    .quizField().textContentType(.emailAddress).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .accessibilityLabel("Your email")
            } else {
                TextField("000000", text: $code)
                    .quizField().keyboardType(.numberPad).textContentType(.oneTimeCode).accessibilityLabel("6-digit code")
            }
            QuizErrorText(text: error)
            QuizButton(sentTo == nil ? "Send me a code" : "Confirm", isBusy: isBusy) { Task { await go() } }
                .disabled(sentTo == nil ? !email.contains("@") : code.filter(\.isNumber).count != 6)
            if sentTo != nil { Button("Change email") { (sentTo, code, error) = (nil, "", nil) }.font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 44) }
        }
        .card()
    }

    private func go() async {
        (isBusy, error) = (true, nil)
        do {
            if let sentTo { try await store.signIn(email: sentTo, code: code) } else {
                let email = email.trimmingCharacters(in: .whitespacesAndNewlines)
                try await store.sendCertificateCode(email: email)
                sentTo = email
            }
        } catch { self.error = error.localizedDescription }
        isBusy = false
    }
}
