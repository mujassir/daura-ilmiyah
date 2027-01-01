import SwiftUI

@main
struct DauraApp: App {
    @State private var model: AppModel
    @UIApplicationDelegateAdaptor(FamilyAppDelegate.self) private var familyDelegate
    @AppStorage("appearance") private var appearance = Appearance.system.rawValue
    @Environment(\.scenePhase) private var scenePhase

    init() {
        News.shared.start(isNewInstall: SharedStore.migrate())
        SupportLanguage.start()
        let model = AppModel()
        _model = State(initialValue: model)
        WidgetSync.start(model)
        // Siri learns the surahs' names, for "Play Surah Yasin in Daura".
        DauraShortcuts.updateAppShortcutParameters()
        FamilyDevice.start()
        Profiles.shared.start(model)
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(Palette.green)
                .onChange(of: appearance, initial: true) { _, value in Appearance(rawValue: value)?.apply() }
        }
        .onChange(of: scenePhase) { _, phase in
            // A widget may have ticked a prayer; and the widgets should show where reading and lessons stopped.
            if phase == .background { Profiles.shared.wentToBackground() } else { Profiles.shared.cameBack() }
            if phase == .active {
                RateApp.used()
                PrayerLog.shared.reload()
                FamilyDevice.opened()
                QuizStore.shared.cameBack()
            }
            WidgetSync.refresh()
        }
    }
}

enum AppTab: Hashable {
    case today, quran, learn, hadith, settings
}

/// How search is named in the sidebar. A child's profile has it without the AI.
@MainActor enum AskName {
    static let title = "Search"
    static var symbol: String { Family.isChildDevice ? "magnifyingglass" : "sparkle.magnifyingglass" }
}

/// Shows the Qur'an tab with its lists, from any other tab.
@Observable @MainActor
final class QuranTab {
    static let shared = QuranTab()
    fileprivate var asked = 0
    func show() { asked += 1 }
}

struct RootView: View {
    @Environment(AppModel.self) private var model
    @SceneStorage("tab") private var tab: AppTab = .today
    /// Prayer times are open on Today.
    @State private var showPrayer = false
    @SceneStorage("pad.section") private var section: PadSection = .today
    @Environment(\.horizontalSizeClass) private var sizeClass
    /// The time of day the Today tab shows.
    @State private var nowIn = PrayerKind.sunrise
    @Environment(\.scenePhase) private var phase
    @State private var family = FamilySession.shared
    /// The code of a "Connect a device" link that opened the app.
    @State private var pairing: PairingCode?
    @State private var profiles = Profiles.shared
    @State private var alerts = FamilyAlerts.shared
    @State private var offer = SupportOffer.shared
    /// Goes up to show Settings from its start, not the page left open in it.
    @State private var settingsTurn = 0
    /// The same for the Qur'an tab.
    @State private var quranTurn = 0
    /// The same for Learn, and Learn Arabic on iPad.
    @State private var learnTurn = 0
    @State private var noArabic = false
    /// A finished lesson that was tapped in an alert.
    @State private var result: FamilyAlerts.Result?
    /// Something for the parent, opened while a child's profile or the profile screen shows. It waits for the check.
    @State private var waiting: ForParent?
    @State private var asking = false
    @State private var started = false
    /// A widget's link opened the app before a profile was chosen, and says where to go after.
    @State private var linked = false
    /// The verse or hadith whose share icon was tapped in a widget.
    @State private var daily = DailyShare.shared
    @State private var sharing: SharePiece?
    @State private var news = News.shared
    @State private var again = ReadingAgain.shared
    @State private var quiz = QuizStore.shared
    @AppStorage(ReadingAyah.openKey) private var isReading = false

    /// It is for the parent, and waits while the app reopened in Reading Mode.
    private var showsNews: Bool {
        started && news.isDue && sharing == nil && !profiles.isChoosing && !Family.isChildDevice && !(again.isShown && isReading)
    }

    private struct PairingCode: Identifiable {
        var code: String
        var id: String { code }
    }

    private enum ForParent {
        case pair(String)
        case result(FamilyAlerts.Result)
        /// A shared conversation, or the course for a link to a lesson it does not have.
        case arabic(ArabicPlace?)
        /// The live quiz, from a reminder or its link. Children do not take part.
        case quiz
    }

    private func open(_ item: ForParent) {
        guard profiles.isMyself else {
            waiting = item
            asking = profiles.childID != nil // on the profile screen the parent chooses Myself there
            return
        }
        waiting = nil
        switch item {
        case .pair(let code): pairing = PairingCode(code: code)
        case .result(let found): result = found
        case .quiz: openQuiz()
        case .arabic(let place):
            guard ArabicStore.isShown else { return noArabic = true }
            ArabicStore.shared.asked = .init(place: place)
            learnTurn += 1
            (tab, section) = (.learn, .arabic)
        }
    }

    /// Looks for the ayah of words that were shared with the app.
    private func takeSharedText() {
        guard let words = SharedText.take() else { return }
        ReadingAgain.shared.skip()
        AyahScan.shared.asked = .words(words)
    }

    /// Closes what is open over the app first: joining is open for a short time only.
    private func openQuiz() {
        guard !quiz.isShown else { return quiz.openAgain() }
        Task {
            // Reading Mode closes in steps of its own, and iOS drops what is to open meanwhile.
            for _ in 0..<40 {
                let window = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first
                guard let root = window?.rootViewController, let over = root.presentedViewController else { break }
                if !over.isBeingDismissed { root.dismiss(animated: false) }
                try? await Task.sleep(for: .milliseconds(50))
            }
            // Locked, or a child's profile chosen, while it waited.
            guard profiles.isMyself, !quiz.isShown else { return }
            quiz.open()
        }
    }

    /// Opens the share preview over Today. On the profile screen it waits until somebody is chosen.
    private func shareDaily() {
        guard let asked = daily.asked else { return }
        ReadingAgain.shared.skip()
        guard !profiles.isChoosing else { return linked = true }
        daily.asked = nil
        (tab, section, showPrayer) = (.today, .today, false)
        sharing = asked.isHadith ? .daily(DailyHadith.on(asked.day)) : .daily(dailyVerse(on: asked.day))
    }

    var body: some View {
        Group {
            // A full iPad window gets the sidebar; the iPhone, and an iPad window too narrow for it, keep the tabs.
            if profiles.isChoosing {
                ProfilesScreen()
            } else if sizeClass == .regular {
                PadRootView(section: $section, turn: learnTurn).id(profiles.turn)
            } else {
                tabs.id(profiles.turn)
            }
        }
        .onChange(of: QuranTab.shared.asked) {
            // From its own reader the list is right behind, as it was left.
            if tab != .quran { quranTurn += 1 }
            (tab, section) = (.quran, .quran)
        }
        .onAppear {
            // On a shared device the app starts on Today, not where the last person, maybe a child, left it.
            guard !started else { return }
            started = true
            if profiles.isOn { (tab, section) = (.today, .today) }
            guard !profiles.isChoosing, profiles.childID == nil, daily.asked == nil, sharing == nil else { return }
            ReadingAgain.shared.start()
            if ReadingAgain.shared.isShown { (tab, section) = (.today, .today) }
        }
        .onChange(of: profiles.current) { _, now in
            guard now != .choosing else { return }
            // A child starts on their lessons, a parent on Today; never in the last person's settings.
            if !linked { (tab, section) = now == .myself ? (.today, .today) : (.learn, PadSection.qaida.allowed) }
            linked = false
            shareDaily()
        }
        .onChange(of: daily.asked, initial: true) { shareDaily() }
        .sharePreview($sharing)
        .onChange(of: profiles.current) { _, now in
            guard let item = waiting, !asking else { return }
            if now == .myself { open(item) } else if now != .choosing { waiting = nil }
        }
        .onChange(of: alerts.tapped, initial: true) { _, tapped in
            guard let tapped else { return }
            alerts.tapped = nil
            ReadingAgain.shared.skip()
            open(.result(tapped))
        }
        .fullScreenCover(isPresented: $asking, onDismiss: {
            guard let item = waiting else { return }
            profiles.isMyself ? open(item) : (waiting = nil)
        }) {
            ParentGate {
                profiles.openMyself()
                asking = false
            } cancel: { asking = false }
        }
        .sheet(item: $result) { FinishedLessonView(result: $0) }
        .fullScreenCover(isPresented: $quiz.isShown) { QuizScreen() }
        .onChange(of: quiz.asked, initial: true) { _, asked in
            guard asked > 0, !Family.isPairedDevice else { return }
            quiz.asked = 0
            ReadingAgain.shared.skip()
            open(.quiz)
        }
        // Somebody else uses the app now, or Myself was locked. The round goes on, and the card leads back to it.
        .onChange(of: profiles.isMyself) { _, isMyself in if !isMyself { quiz.close() } }
        .modifier(AyahScanCover(waits: profiles.isChoosing))
        // Siri: "Open Surah Yasin", and "Continue reading". The Qur'an tab opens the surah itself.
        .onChange(of: SiriRoute.shared.surah, initial: true) { _, surah in
            guard surah != nil else { return }
            ReadingAgain.shared.skip()
            (tab, section) = (.quran, .quran)
        }
        .onChange(of: SiriRoute.shared.continues, initial: true) { _, asked in
            guard asked > 0 else { return }
            (tab, section) = (.today, .today)
            ReadingAgain.shared.open()
        }
        // The share sheet could not open the app, so the words waited for it.
        .onChange(of: phase, initial: true) { _, now in if now == .active { takeSharedText() } }
        .onOpenURL { url in
            // The link says where to go.
            ReadingAgain.shared.skip()
            // The Camera app read a parent's "Connect a device" code.
            if let code = FamilyLink.code(from: url) {
                if FamilyAPI.isSetUp, family.role == .none { open(.pair(code)) }
                return
            }
            if QuizLink.isLink(url) { return quiz.asked += 1 }
            if ArabicPlace.isLink(url) { return open(.arabic(ArabicPlace(link: url))) }
            // Words from the share sheet, to find their ayah; or the camera, on a page of the Qur'an.
            if SharedText.isLink(url) { return takeSharedText() }
            if SharedText.isScanLink(url) { return AyahScan.shared.asked = .camera }
            guard let link = DauraLink(url: url) else { return }
            tab = AppTab(link)
            showPrayer = [.prayer, .tracker, .qibla].contains(link)
            section = PadSection(link)
            linked = profiles.isChoosing
        }
        .task {
            if model.location == nil { model.locate() }
            await model.renewAzan()
        }
        .task(id: phase) {
            // The place can change too, so it looks again every minute.
            while phase != .background, !Task.isCancelled {
                let now = Date()
                let span = PrayerSpan(now: now, place: .current(model))
                if nowIn != span.from.kind { nowIn = span.from.kind }
                let left = span.to.date.timeIntervalSince(now)
                try? await Task.sleep(for: .seconds(left > 0 ? min(60, left + 0.1) : 60))
            }
        }
        .onChange(of: phase) { _, now in
            // Clears a finished Live Activity and plans the next ones, which iOS allows only while Daura is open.
            if now == .active { Task { await model.renewAzan() } }
        }
        // A review day rings once. Those further on get their places whenever Daura opens.
        .onChange(of: phase, initial: true) { _, now in if now == .active { Task { await TazkiyahReminder.renewOnOpen() } } }
        .task(id: family.isPairedDevice) {
            // A child's device left open learns within half a minute that a parent removed it.
            while family.isPairedDevice, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(30))
                if UIApplication.shared.applicationState == .active, family.isPairedDevice { await family.refresh() }
            }
        }
        .sheet(item: $pairing) { pairing in
            NavigationStack { PairDeviceView(code: pairing.code) }
        }
        .alert("Learn Arabic", isPresented: $noArabic) {} message: { Text("Learn Arabic is not available on this device.") }
        .alert("Family", isPresented: Binding(get: { family.notice != nil }, set: { if !$0 { family.notice = nil } })) {
            Button("OK") { family.notice = nil }
        } message: {
            Text(family.notice ?? "")
        }
        .alert("Use \(offer.language?.name ?? "") across the app?", isPresented: Binding(get: { offer.language != nil }, set: { if !$0 { offer.language = nil } })) {
            Button("Change in Settings") {
                settingsTurn += 1
                (tab, section) = (.settings, .settings)
            }
            Button("Not Now", role: .cancel) {}
        } message: {
            Text("You changed the translation here only. Supporting Language in Settings also shows the names in Learn in this language.")
        }
        .accessibilityHidden(showsNews)
        .overlay {
            if showsNews {
                NewsSplash { withAnimation(.easeOut(duration: 0.35)) { news.close() } }.transition(.opacity)
            }
        }
        .statusBarHidden(showsNews)
    }

    private var tabs: some View {
        TabView(selection: $tab) {
            Tab("Today", image: nowIn.tabImage, value: AppTab.today) {
                NavigationStack { HomeView(tab: $tab, showPrayer: $showPrayer) }
            }
            Tab("Qur'an", systemImage: "book", value: AppTab.quran) {
                NavigationStack { QuranListView() }.id(quranTurn)
            }
            Tab("Learn", systemImage: "graduationcap", value: AppTab.learn) {
                NavigationStack { LearnHubView() }.id(learnTurn)
            }
            // A child has their lessons only.
            if !Family.isChildDevice {
                Tab("Hadith", image: "tab-hadith", value: AppTab.hadith) {
                    NavigationStack { LearnDuaView(book: .hadith) }
                }
            }
            Tab("Settings", systemImage: "gearshape", value: AppTab.settings) {
                NavigationStack { SettingsView(showsDone: false) }.id(settingsTurn)
            }
        }
    }
}

extension AppTab {
    /// The tab a widget's link opens on iPhone.
    init(_ link: DauraLink) {
        switch link {
        // Prayer times open from Today.
        case .today, .prayer, .tracker, .qibla: self = .today
        case .quran: self = .quran
        case .learn, .qaida, .nazra, .hifz: self = .learn
        }
    }
}

extension PadSection {
    /// The sidebar section a widget's link opens on iPad.
    init(_ link: DauraLink) {
        switch link {
        case .today: self = .today
        case .quran: self = .quran
        case .learn, .qaida: self = .qaida
        case .nazra: self = .nazra
        case .hifz: self = .hifz
        case .prayer: self = .prayer
        case .tracker: self = .tracker
        case .qibla: self = .qibla
        }
    }
}

private extension PrayerKind {
    /// The sun or moon of the Today tab while this time lasts.
    var tabImage: String {
        switch self {
        case .fajr: "tab-today-fajr"
        case .sunrise: "tab-today-morning"
        case .dhuhr: "tab-today-noon"
        case .asr: "tab-today-afternoon"
        case .maghrib: "tab-today-evening"
        case .isha: "tab-today-night"
        }
    }
}

extension AppTab: RawRepresentable {
    init?(rawValue: String) {
        switch rawValue {
        case "today": self = .today
        case "quran": self = .quran
        case "learn": self = .learn
        case "hadith": self = .hadith
        case "settings": self = .settings
        default: return nil
        }
    }

    var rawValue: String {
        switch self {
        case .today: "today"
        case .quran: "quran"
        case .learn: "learn"
        case .hadith: "hadith"
        case .settings: "settings"
        }
    }
}
