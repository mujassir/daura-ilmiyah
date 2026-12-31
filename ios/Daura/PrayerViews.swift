import Combine
import CoreLocation
import MapKit
import SwiftUI
import UIKit

extension PrayerKind {
    var tint: Color {
        switch self {
        case .fajr: .indigo
        case .sunrise: .orange
        case .dhuhr: .yellow
        case .asr: .orange
        case .maghrib: .pink
        case .isha: .purple
        }
    }
}

/// The top of the Prayer screen: a ring that fills up to the next prayer, with the countdown in it and the day's other
/// prayers in the corners. Those that have passed are dimmed, and the one whose time it is now has a gold name.
struct PrayerRingCard: View {
    @Environment(AppModel.self) private var model
    private static let diameter: CGFloat = 224
    private static let line: CGFloat = 15

    var body: some View {
        HeroCard(patternSize: 400, patternOffset: CGSize(width: 0, height: 24)) {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                content(now: context.date, place: PrayerPlace.current(model))
            }
        }
        // The ring keeps its size, so the text in it can only grow so far.
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }

    private func content(now: Date, place: PrayerPlace) -> some View {
        let span = PrayerSpan(now: now, place: place)
        let others = others(now: now, place: place, next: span.to.kind)
        return VStack(spacing: 14) {
            VStack(spacing: 3) {
                Text(PrayerCalculator.hijri(now)).font(.headline).foregroundStyle(Palette.goldOnGreen)
                // Not a Label: a list spreads its icon and text apart.
                HStack(spacing: 4) {
                    Image(systemName: place.isEstimate ? "clock" : "location.fill")
                    Text(place.name)
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(.white.opacity(0.75))
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(place.isEstimate ? "Times for \(place.name), from your time zone" : "Times for \(place.name)")
            }
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, 64) // clear of the corners
            ring(span, now: now)
        }
        .frame(maxWidth: .infinity)
        .overlay {
            VStack {
                HStack { corner(others[0], .leading, span, now); Spacer(); corner(others[1], .trailing, span, now) }
                Spacer()
                HStack { corner(others[2], .leading, span, now); Spacer(); corner(others[3], .trailing, span, now) }
            }
        }
    }

    /// Four of today's prayers, without the next one, which is in the ring. While that is sunrise, Fajr is left out too.
    private func others(now: Date, place: PrayerPlace, next: PrayerKind) -> [PrayerMoment] {
        PrayerCalculator.times(latitude: place.latitude, longitude: place.longitude, on: now)
            .filter { $0.kind != .sunrise && $0.kind != next }.suffix(4)
    }

    private func ring(_ span: PrayerSpan, now: Date) -> some View {
        let progress = span.progress(now)
        return ZStack {
            Circle().inset(by: Self.line / 2).stroke(.white.opacity(0.14), lineWidth: Self.line)
            Circle().inset(by: Self.line / 2)
                .trim(from: 0, to: max(0.001, progress))
                .stroke(Palette.goldOnGreen, style: StrokeStyle(lineWidth: Self.line, lineCap: .round))
                .rotationEffect(.degrees(-90))
            Circle().fill(.white)
                .frame(width: Self.line + 8, height: Self.line + 8)
                .shadow(color: .black.opacity(0.25), radius: 3)
                .offset(y: -(Self.diameter - Self.line) / 2)
                .rotationEffect(.degrees(progress * 360))
            VStack(spacing: 1) {
                Text(span.countdown(now))
                    .font(.title.weight(.bold))
                    .monospacedDigit()
                    .contentTransition(.numericText(countsDown: true))
                    .foregroundStyle(Palette.goldOnGreen)
                Text("left until").font(.subheadline).foregroundStyle(.white.opacity(0.8))
                Text(span.to.kind.title).font(.largeTitle.weight(.bold))
                Text(span.to.date.shortTime).font(.headline.weight(.medium)).foregroundStyle(.white.opacity(0.85))
            }
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, Self.line + 12)
        }
        .frame(width: Self.diameter, height: Self.diameter)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Next is \(span.to.kind.title) at \(span.to.date.shortTime), in \(span.spoken(now))")
    }

    private func corner(_ prayer: PrayerMoment, _ side: HorizontalAlignment, _ span: PrayerSpan, _ now: Date) -> some View {
        let isNow = prayer.kind == span.from.kind && prayer.date <= now
        let passed = prayer.date <= now && !isNow
        return VStack(alignment: side, spacing: 1) {
            Text(prayer.kind.title)
                .font(.footnote.weight(.medium))
                .foregroundStyle(isNow ? Palette.goldOnGreen : .white.opacity(0.75))
            Text(prayer.date.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute()))
                .font(.headline.monospacedDigit())
        }
        .opacity(passed ? 0.6 : 1)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(prayer.kind.title), \(prayer.date.shortTime)\(isNow ? ", now" : passed ? ", passed" : "")")
    }
}

struct PrayerTimesView: View {
    @Environment(AppModel.self) private var model
    @State private var dayOffset = 0
    @State private var showAlert = false
    @State private var now = Date()

    private var day: Date { Calendar.current.date(byAdding: .day, value: dayOffset, to: Date()) ?? Date() }

    var body: some View {
        List {
            Section {
                PrayerRingCard()
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
            }

            if let error = model.locationError, model.location == nil {
                Section {
                    Label(error, systemImage: "location.slash")
                    Button("Try Again") { model.locate(asked: true) }
                    if model.locationDenied { OpenSettingsButton() }
                }
            }

            if let location = model.location {
                Section {
                    let rows = PrayerCalculator.times(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude, on: day)
                    let next = PrayerCalculator.next(after: now, latitude: location.coordinate.latitude, longitude: location.coordinate.longitude)
                    ForEach(rows) { row in
                            let isNext = dayOffset == 0 && row.kind == next.kind && Calendar.current.isDate(next.date, inSameDayAs: day)
                            HStack(spacing: 14) {
                                Image(systemName: row.kind.symbol)
                                    .symbolRenderingMode(.hierarchical)
                                    .foregroundStyle(row.kind.tint)
                                    .font(.title3)
                                    .frame(width: 30)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(row.kind.title)
                                        .font(.body.weight(isNext ? .bold : .medium))
                                        .foregroundStyle(row.kind == .sunrise ? .secondary : Palette.ink)
                                    if isNext {
                                        Text("Next").font(.caption.weight(.semibold)).foregroundStyle(Palette.green)
                                    }
                                }
                                Spacer()
                                Text(row.kind.arabic).arabicFont(size: 16, relativeTo: .subheadline).foregroundStyle(Palette.muted)
                                VStack(alignment: .trailing, spacing: 1) {
                                    Text(row.date.formatted(date: .omitted, time: .shortened))
                                        .font(.body.weight(isNext ? .bold : .regular).monospacedDigit())
                                    IqamahNote(prayer: row)
                                }
                                .frame(minWidth: 76, alignment: .trailing)
                            }
                            .padding(.vertical, 4)
                            .listRowBackground(isNext ? Palette.green.opacity(0.14) : Palette.card)
                            .accessibilityElement(children: .combine)
                    }
                } header: {
                    HStack {
                        Button { dayOffset -= 1 } label: { Image(systemName: "chevron.left") }
                            .accessibilityLabel("Previous day")
                        Spacer()
                        VStack(spacing: 1) {
                            Text(dayOffset == 0 ? "Today" : day.formatted(.dateTime.weekday(.wide).day().month()))
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(Palette.ink)
                            Text(PrayerCalculator.hijri(day)).font(.caption)
                        }
                        .textCase(nil)
                        .onTapGesture { dayOffset = 0 }
                        Spacer()
                        Button { dayOffset += 1 } label: { Image(systemName: "chevron.right") }
                            .accessibilityLabel("Next day")
                    }
                    .font(.body.weight(.semibold))
                    .padding(.bottom, 4)
                }

                Section {
                    SalahAlertSwitch(opens: $showAlert)
                    if model.azanEnabled {
                        NavigationLink { SalahAlertView() } label: { IqamahTimesLabel() }
                    }
                } footer: {
                    Text("A notification at the salah time, at iqamah or at both, even when Daura is closed.")
                }
            }

            Section("Prayer") {
                NavigationLink { QiblaView() } label: {
                    FeatureRow(title: "Qibla", subtitle: "Face the Kaaba", symbol: "location.north.line.fill", tint: Palette.green)
                }
                NavigationLink { TasbeehView() } label: { TasbeehRow() }
            }

            Section {
                UpdateLocationButton()
            } footer: {
                Text("Umm al-Qura method, worked out on this \(Device.name) from \(model.placeName == AppModel.unnamedPlace ? "your location" : model.placeName). Your local mosque may differ by a few minutes.")
            }
        }
        .listStyle(.insetGrouped)
        .dauraScreen()
        .navigationTitle("Prayer")
        .navigationDestination(isPresented: $showAlert) { SalahAlertView() }
        .onAppear { if model.location == nil { model.locate() } }
        .remindersBlockedAlert()
        .locationFailedAlert()
        .refreshable { model.locate(asked: true) }
        .task {
            while !Task.isCancelled {
                now = Date()
                try? await Task.sleep(for: .seconds(30))
            }
        }
    }
}

struct QiblaView: View {
    @Environment(AppModel.self) private var model
    @StateObject private var compass = Compass()

    var body: some View {
        Group {
            if let error = model.locationError, model.location == nil {
                ContentUnavailableView {
                    Label("Location needed", systemImage: "location.slash")
                } description: {
                    Text(error)
                } actions: {
                    Button("Try Again") { model.locate(asked: true) }.buttonStyle(.borderedProminent)
                    if model.locationDenied { OpenSettingsButton() }
                }
                .dauraScreen()
            } else if let location = model.location {
                QiblaCompass(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude, compass: compass)
            } else {
                LoadingState(text: "Finding your location…").dauraScreen()
            }
        }
        .navigationTitle("Qibla")
        .locationFailedAlert()
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if model.location == nil { model.locate() }
            compass.start()
        }
        .onDisappear { compass.stop() }
    }
}

/// The dial and its words, once the place is known. When the phone points to the Qibla the whole screen is green, in the
/// light look too.
private struct QiblaCompass: View {
    var latitude: Double
    var longitude: Double
    @ObservedObject var compass: Compass
    @State private var map: QiblaMap?
    /// The heading, going on past 360 and below 0, so that the dial takes the short way round.
    @State private var shown = 0.0
    @State private var aligned = false
    @ScaledMetric private var sunSize = 44.0

    /// An approximate place can be a few kilometres off, which turns the Qibla when the Kaaba is this near.
    private static let near = 40.0

    private var bearing: Double { Geo.qibla(lat: latitude, lng: longitude) }
    private var distance: Double { Geo.distanceKm(latitude, longitude, Geo.kaaba.lat, Geo.kaaba.lng) }

    var body: some View {
        TimelineView(.everyMinute) { context in
            let sun = PrayerCalculator.sunPlace(latitude: latitude, longitude: longitude, at: context.date)
            GeometryReader { room in
                // On a phone on its side the dial still fits on the screen.
                let side = min(room.size.width, 520, max(room.size.height * 0.62, 260))
                ScrollView {
                    VStack(spacing: 14) {
                        Spacer(minLength: 0)
                        words.padding(.horizontal, 20)
                        Spacer(minLength: 0)
                        QiblaDial(heading: compass.isMissing ? 0 : shown, hasCompass: !compass.isMissing, bearing: bearing, aligned: aligned, map: map, sun: sun.showsTheWay ? sun.azimuth : nil)
                            .frame(width: side, height: side)
                        Spacer(minLength: 0)
                        VStack(spacing: 14) {
                            if sun.showsTheWay { sunCheck(Geo.sunWords(qibla: bearing, sun: sun)) }
                            HStack(alignment: .firstTextBaseline) {
                                Text("Qibla \(Int(bearing.rounded()))° from north")
                                Spacer(minLength: 12)
                                Text("Kaaba \(Int(distance.rounded()).formatted()) km").multilineTextAlignment(.trailing)
                            }
                            .font(.subheadline)
                            .foregroundStyle(muted)
                            hints
                        }
                        .padding(.horizontal, 20)
                        .frame(maxWidth: 560)
                        Spacer(minLength: 0)
                    }
                    .padding(.bottom, 12)
                    .frame(maxWidth: .infinity, minHeight: room.size.height)
                }
                .scrollBounceBehavior(.basedOnSize)
            }
        }
        .modifier(QiblaGround(aligned: aligned))
        .animation(.easeInOut(duration: 0.3), value: aligned)
        .sensoryFeedback(.success, trigger: aligned) { _, new in new }
        .onChange(of: compass.heading, initial: true) { _, heading in
            guard let heading else { return }
            let step = Geo.turn(to: heading, from: shown)
            withAnimation(.smooth(duration: 0.25)) { shown += step }
            align()
        }
        .onChange(of: bearing) { align() }
        .task(id: [latitude, longitude]) {
            let (latitude, longitude) = (latitude, longitude)
            map = await Task.detached { QiblaMap(land: QiblaMap.land, latitude: latitude, longitude: longitude) }.value
        }
    }

    private var turn: Double { Geo.turn(to: bearing, from: compass.heading ?? 0) }
    private var muted: Color { aligned ? QiblaColors.mutedOnGreen : Palette.muted }

    /// It stays aligned a little longer than it takes to become so, or it would flicker at the edge.
    private func align() {
        guard compass.heading != nil else { return }
        aligned = abs(turn) < (aligned ? 7 : 5)
    }

    /// VoiceOver hears a change of side and the Qibla being met, not every degree.
    @ViewBuilder private var words: some View {
        let degrees = Int(abs(turn).rounded()), side = turn > 0 ? "Turn right" : "Turn left"
        VStack(spacing: 4) {
            if compass.isMissing {
                Text("\(Int(bearing.rounded()))° \(Qibla.compass(bearing))").font(.title.weight(.bold)).foregroundStyle(Palette.ink)
                Text("This \(Device.name) has no compass. The Qibla is \(Int(bearing.rounded()))° clockwise from true north, as drawn below.")
                    .font(.body).foregroundStyle(muted)
            } else if compass.heading != nil {
                Text(aligned ? "You are facing the Qibla" : "\(side) \(degrees)°")
                    .font(.title.weight(.bold).monospacedDigit())
                    .foregroundStyle(aligned ? .white : Palette.ink)
                    .accessibilityLabel(aligned ? "You are facing the Qibla" : side)
                Text(aligned ? "Lay your mat along the \(Device.name)" : "until the prayer mat points straight up")
                    .font(.body)
                    .foregroundStyle(muted)
                    .accessibilityLabel(aligned ? "Lay your mat along the \(Device.name)" : "\(degrees) degrees, until the prayer mat points straight up")
            }
        }
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
        .onChange(of: aligned) { _, new in if new { AccessibilityNotification.Announcement("You are facing the Qibla").post() } }
    }

    private func sunCheck(_ words: String) -> some View {
        HStack(spacing: 14) {
            Image("QiblaSun").resizable().scaledToFit().frame(width: sunSize, height: sunSize).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text("Check with the sun").font(.headline).foregroundStyle(aligned ? .white : Palette.ink)
                Text("When you face the Qibla now, the sun is \(words).").font(.subheadline).foregroundStyle(muted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
        }
        .padding(14)
        .background(aligned ? QiblaColors.cardOnGreen : Palette.card, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder private var hints: some View {
        Group {
            if distance < Self.near {
                Text("You are close to the Kaaba, and Daura knows only roughly where you are. Follow the signs and the rows of the mosque here.")
                    .foregroundStyle(aligned ? Palette.goldOnGreen : Palette.goldDeep)
            }
            if !compass.isMissing {
                Text("Hold your \(Device.name) flat, away from metal and magnets.").foregroundStyle(muted)
            }
        }
        .font(.footnote)
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// The colour of the whole screen, with the bar at the top.
private struct QiblaGround: ViewModifier {
    var aligned: Bool

    func body(content: Content) -> some View {
        let ground = aligned ? Palette.greenDeep : Palette.canvas
        content
            .background(ground.ignoresSafeArea())
            .toolbarBackground(ground, for: .navigationBar)
            .toolbarBackgroundVisibility(aligned ? .visible : .automatic, for: .navigationBar)
            .toolbarColorScheme(aligned ? .dark : nil, for: .navigationBar)
    }
}

/// The sea, the land, the line to the Kaaba, the ring and the letters.
private struct QiblaColors {
    var sea, land, way, ring, ink, north: Color

    static let usual = QiblaColors(
        sea: adaptive(0xD5E8EF, 0x16303A), land: adaptive(0xA9C79C, 0x3C5F49), way: adaptive(0x8A5A00, 0xFFD98A),
        ring: adaptive(0x2B2F33, 0x8E9297), ink: adaptive(0x3A4046, 0xE6EBE7), north: adaptive(0xA31D12, 0xFFB3A8))
    static let aligned = QiblaColors(
        sea: adaptive(0x184733), land: adaptive(0x35795A), way: adaptive(0xFFD98A), ring: adaptive(0xE4BF71), ink: adaptive(0xE6EBE7), north: adaptive(0xFFB3A8))
    static let mutedOnGreen = adaptive(0xCFE0D5)
    static let cardOnGreen = adaptive(0x1D5139)

    private static func adaptive(_ light: Int, _ dark: Int? = nil) -> Color {
        func color(_ hex: Int) -> UIColor {
            UIColor(red: CGFloat(hex >> 16) / 255, green: CGFloat(hex >> 8 & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
        }
        return Palette.adaptive(light: color(light), dark: color(dark ?? light))
    }
}

/// The world around this place, turning with the phone, and on it the prayer mat that points to the Kaaba. The Kaaba and
/// the sun are outside the ring, each in its true direction. The arrow at the top stays, and is where the phone points.
/// All sizes are parts of a dial 390 wide. The Android app draws the same (QiblaScreen.kt).
private struct QiblaDial: View, Animatable {
    var heading: Double
    var hasCompass: Bool
    var bearing: Double
    var aligned: Bool
    var map: QiblaMap?
    /// Its direction from north; nil when it shows no direction.
    var sun: Double?

    var animatableData: Double {
        get { heading }
        set { heading = newValue }
    }

    var body: some View {
        let colors = aligned ? QiblaColors.aligned : .usual
        Canvas { context, size in
            let unit = Double(min(size.width, size.height)) / 390, radius = 121 * unit
            context.translateBy(x: size.width / 2, y: size.height / 2)

            func circle(_ radius: Double, at center: CGPoint = .zero) -> Path {
                Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
            }
            /// A place on the turning dial, in units from the middle.
            func spot(_ degrees: Double, _ distance: Double) -> CGPoint {
                let angle = (degrees - heading) * .pi / 180
                return CGPoint(x: sin(angle) * distance * unit, y: -cos(angle) * distance * unit)
            }
            func picture(_ name: String, _ width: Double, _ height: Double, at center: CGPoint, in context: GraphicsContext) {
                context.draw(Image(name), in: CGRect(x: center.x - width * unit / 2, y: center.y - height * unit / 2, width: width * unit, height: height * unit))
            }

            context.fill(circle(128 * unit), with: .color(colors.ring))
            context.fill(circle(radius), with: .color(colors.sea))
            if let map {
                var world = context
                world.clip(to: circle(radius))
                world.rotate(by: .degrees(-heading))
                world.scaleBy(x: radius, y: radius)
                world.fill(map.path, with: .color(colors.land), style: FillStyle(eoFill: true))
            }

            var toKaaba = context
            toKaaba.rotate(by: .degrees(bearing - heading))
            toKaaba.stroke(Path { $0.move(to: .zero); $0.addLine(to: CGPoint(x: 0, y: -120 * unit)) }, with: .color(colors.way),
                           style: StrokeStyle(lineWidth: 3 * unit, dash: [5 * unit, 4 * unit]))
            if let map {
                let makkah = CGPoint(x: 0, y: -map.kaaba * radius)
                toKaaba.fill(circle(7 * unit, at: makkah), with: .color(colors.sea))
                toKaaba.fill(circle(5 * unit, at: makkah), with: .color(colors.way))
            }

            for (index, letter) in ["N", "E", "S", "W"].enumerated() {
                context.draw(Text(letter).font(.system(size: 16 * unit, weight: .bold)).foregroundStyle(index == 0 ? colors.north : colors.ink), at: spot(Double(index) * 90, 97))
            }
            picture("QiblaMat", 92 * 0.7, 148 * 0.7, at: .zero, in: toKaaba)
            // Behind the Kaaba, where both are in the same direction.
            if let sun { picture("QiblaSun", 46, 46, at: spot(sun, 154), in: context) }
            picture("QiblaKaaba", 68, 68, at: spot(bearing, 162), in: context)

            // Where the phone points. Without a compass there is none, and north is up.
            if hasCompass { context.fill(Path {
                $0.move(to: CGPoint(x: 0, y: -127 * unit))
                $0.addLine(to: CGPoint(x: 12 * unit, y: -107 * unit))
                $0.addLine(to: CGPoint(x: -12 * unit, y: -107 * unit))
                $0.closeSubpath()
            }, with: .color(colors.ring)) }
        }
        // The words say all of this.
        .accessibilityHidden(true)
    }
}

final class Compass: NSObject, ObservableObject, CLLocationManagerDelegate {
    /// nil until the compass has said something.
    @Published var heading: Double?
    /// Some iPads have no compass.
    let isMissing = !CLLocationManager.headingAvailable()
    private let manager = CLLocationManager()

    override init() {
        super.init()
        manager.delegate = self
        manager.headingFilter = 1
    }

    func start() { manager.startUpdatingHeading() }
    func stop() { manager.stopUpdatingHeading() }

    func locationManager(_ manager: CLLocationManager, didUpdateHeading newHeading: CLHeading) {
        let value = newHeading.trueHeading >= 0 ? newHeading.trueHeading : newHeading.magneticHeading
        DispatchQueue.main.async { self.heading = value }
    }
}

struct DuasView: View {
    @State private var category: String?
    @State private var sharing: SharePiece?
    @State private var query: String
    /// The same choice as in Learn's Duas, but here it is shown until somebody turns it off.
    @AppStorage(LearnBook.duas.pronunciation) private var pronunciation = true
    private let duas: [Dua] = Bundle.main.decode("duas.json")
    private let categories = ["Morning & evening", "After salah", "Mosque", "Home", "Food", "Travel", "Sleep", "Knowledge", "From the Qur'an"]

    /// Opens with a search already made, to show one dua.
    init(query: String = "") { _query = State(initialValue: query) }

    private var shown: [Dua] {
        duas.filter { dua in
            (category == nil || dua.category == category)
                && (query.isEmpty || dua.title.localizedCaseInsensitiveContains(query) || dua.meaning.localizedCaseInsensitiveContains(query))
        }
    }

    var body: some View {
        List {
            ForEach(shown) { dua in
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(dua.title).font(.headline)
                        Spacer()
                        if let times = dua.times { Badge(text: times, tint: Palette.goldDeep) }
                    }
                    ArabicVerseText(dua.arabic, size: 24, relativeTo: .title2)
                    if pronunciation { Text(dua.translit).font(.subheadline).italic().foregroundStyle(Palette.muted) }
                    Text(dua.meaning).font(.body)
                    Text(dua.source).font(.caption).foregroundStyle(Color(uiColor: .tertiaryLabel))
                }
                .padding(.vertical, 8)
                .textSelection(.enabled)
                .contextMenu {
                    Button {
                        UIPasteboard.general.string = "\(dua.arabic)\n\(dua.meaning)"
                    } label: { Label("Copy", systemImage: "doc.on.doc") }
                    Button { sharing = .dua(dua) } label: {
                        Label("Share", systemImage: "square.and.arrow.up")
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .dauraScreen()
        .navigationTitle("Duas")
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Menu {
                    Toggle(isOn: $pronunciation) { Label("Pronunciation", systemImage: "textformat.abc") }
                } label: { Label("More", systemImage: "ellipsis") }
            }
        }
        .sharePreview($sharing)
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search duas")
        .safeAreaInset(edge: .top, spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    chip("All", selected: category == nil) { category = nil }
                    ForEach(categories, id: \.self) { item in
                        chip(item, selected: category == item) { category = item }
                    }
                }
                .padding(.horizontal)
                .padding(.vertical, 8)
            }
            .background(Palette.canvas.opacity(0.95))
        }
        .overlay {
            if shown.isEmpty { ContentUnavailableView.search(text: query) }
        }
        .sensoryFeedback(.selection, trigger: category)
    }

    private func chip(_ title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.subheadline.weight(.medium))
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(selected ? AnyShapeStyle(Palette.green) : AnyShapeStyle(Palette.card), in: Capsule())
                .overlay(Capsule().strokeBorder(selected ? .clear : Palette.line))
                .foregroundStyle(selected ? .white : Palette.ink)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

struct Dua: Decodable, Identifiable {
    var title: String
    var category: String
    var arabic: String
    var translit: String
    var meaning: String
    var source: String
    var times: String?
    var id: String { title }
}

extension Bundle {
    func decode<T: Decodable>(_ name: String) -> T {
        let url = self.url(forResource: name, withExtension: nil)
            ?? self.url(forResource: (name as NSString).deletingPathExtension, withExtension: (name as NSString).pathExtension)
        guard let url, let data = try? Data(contentsOf: url), let value = try? JSONDecoder().decode(T.self, from: data) else {
            preconditionFailure("Missing \(name)")
        }
        return value
    }
}
