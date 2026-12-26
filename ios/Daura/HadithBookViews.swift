import SwiftUI
import UIKit

// The hadith books in Learn: the second tab of Hadith (LearnDua.swift), a book's chapters, and a chapter to read.

/// The tabs of Hadith.
enum HadithTab: String, CaseIterable {
    case day = "Day to Day", books = "Books"
}

struct HadithTabs: View {
    @Binding var tab: HadithTab

    var body: some View {
        HStack(spacing: 0) {
            ForEach(HadithTab.allCases, id: \.self) { one in
                Button { withAnimation(.snappy) { tab = one } } label: {
                    Text(one.rawValue).font(.subheadline.weight(.semibold))
                        .lineLimit(1).minimumScaleFactor(0.5).padding(.horizontal, 14)
                        .foregroundStyle(Palette.ink)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(tab == one ? AnyShapeStyle(Palette.gold.opacity(0.24)) : AnyShapeStyle(.clear))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(tab == one ? .isSelected : [])
            }
        }
        .clipShape(Capsule())
        .overlay { Capsule().strokeBorder(Palette.muted.opacity(0.5)) }
        .frame(maxWidth: 520)
        .frame(maxWidth: .infinity)
    }
}

/// The search of Hadith and Duas. It opens with the keyboard; the cross clears it and closes it.
struct LearnSearchField: View {
    @Binding var query: String
    var prompt: String
    var close: () -> Void
    @FocusState private var isTyping: Bool

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").foregroundStyle(Palette.muted).accessibilityHidden(true)
            TextField(prompt, text: $query)
                .focused($isTyping)
                .submitLabel(.search)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .foregroundStyle(Palette.ink)
                .frame(minHeight: 52)
            Button(action: close) {
                Image(systemName: "xmark").font(.footnote.weight(.bold)).foregroundStyle(Palette.ink)
                    .frame(width: 30, height: 30).background(Palette.muted.opacity(0.18), in: Circle())
                    .frame(width: 44, height: 52).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Close search")
        }
        .padding(.leading, 16)
        .padding(.trailing, 6)
        .background(Palette.muted.opacity(0.14), in: Capsule())
        .contentShape(Capsule())
        .onTapGesture { isTyping = true }
        .onAppear { isTyping = true }
    }
}

/// Where someone is in the books: a chapter, and the hadith to begin at.
struct HadithSpot: Hashable {
    var chapter: HadithChapter
    var hadith: Int?
}

/// The hadith last read in the books. 0: none.
private let lastKey = "hadith.books.last"

// MARK: - The books

/// What is under the tab "Books": a loader until the books are here, then the books, or what the search found.
struct HadithBooksView: View {
    var query: String
    @State private var library = HadithLibrary.shared
    @State private var found: [HadithEntry]?
    @AppStorage(LearnBook.hadith.meaning) private var meaning: DuaMeaning = .standard
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var isWide = false

    /// Three across, or six where there is room, so that Sihah Sitta fills its rows. Fewer in the largest text sizes.
    private var columns: [GridItem] {
        let count = typeSize.isAccessibilitySize ? (isWide ? 3 : 2) : (isWide ? 6 : 3)
        return Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: count)
    }

    private var wanted: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let text = library.text {
                if wanted.isEmpty { books(text) } else { results(text) }
            } else {
                loader
            }
        }
        .frame(maxWidth: 960)
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: Bool.self) { $0.size.width >= 680 } action: { isWide = $0 }
        // Whoever comes to the tab wants the books: try again what did not work in the background.
        .onAppear { library.prepare() }
        .task(id: "\(wanted) \(library.canSearch) \(library.text != nil)") {
            guard !wanted.isEmpty else { found = nil; return }
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            let result = await library.find(wanted)
            if !Task.isCancelled { found = result }
        }
    }

    private var loader: some View {
        VStack(spacing: 14) {
            if let error = library.error {
                Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundStyle(Palette.goldDeep).accessibilityHidden(true)
                Text(error).font(.subheadline).foregroundStyle(Palette.ink).multilineTextAlignment(.center)
                Button("Try Again") { library.prepare() }.primaryActionStyle()
            } else {
                let share = library.progress ?? 0
                Image(systemName: "books.vertical.fill").font(.largeTitle).foregroundStyle(Palette.goldDeep)
                    .symbolEffect(.pulse).accessibilityHidden(true)
                Text(share < 1 ? "Downloading the six books" : "Opening the books").font(.headline).foregroundStyle(Palette.ink)
                Group { if share > 0, share < 1 { ProgressView(value: share) } else { ProgressView().controlSize(.large) } }
                    .tint(Palette.gold)
                Text(share > 0 && share < 1 ? "\(Int(share * 100))% of \(HadithLibrary.megabytes) MB" : "\(HadithLibrary.megabytes) MB, only once")
                    .font(.footnote.monospacedDigit()).foregroundStyle(Palette.muted)
                Text("After this they open without internet. You can go on reading Day to Day meanwhile.")
                    .font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .card(padding: 20)
        .accessibilityElement(children: library.error == nil ? .combine : .contain)
    }

    @ViewBuilder private func books(_ text: HadithText) -> some View {
        shelf("Sihah Sitta", text.books.filter(\.isSihahSitta))
        shelf("More books", HadithBook.more)
        if let share = library.indexing {
            HStack(spacing: 10) {
                ProgressView()
                Text("Getting the search ready, \(Int(share * 100))%. You can read already.").font(.footnote.monospacedDigit()).foregroundStyle(Palette.muted)
            }
            .padding(.top, 4)
        }
        Text("Each hadith shows its number and its grade. The books of Nasa’i, Abu Dawud, Tirmidhi and Ibn Majah also have weak hadith, which are marked.\n\nEach of the other books is downloaded when you first open it. Many of their hadith have no grade here and are marked “Not graded”; they can be weak too.")
            .font(.footnote).foregroundStyle(Palette.muted).padding(.top, 4)
    }

    /// The books under one heading, each as its cover.
    @ViewBuilder private func shelf(_ title: String, _ books: [HadithBook]) -> some View {
        if !books.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .firstTextBaseline) {
                    Text(title).font(.headline).foregroundStyle(Palette.ink)
                    Spacer(minLength: 8)
                    Text("\(books.count) books").font(.subheadline).foregroundStyle(Palette.muted)
                }
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
                LazyVGrid(columns: columns, spacing: 20) {
                    ForEach(books) { book in
                        NavigationLink { HadithBookView(book: book) } label: { HadithBookTile(book: book) }.buttonStyle(.plain)
                    }
                }
            }
            .padding(.top, 4)
        }
    }

    @ViewBuilder private func results(_ text: HadithText) -> some View {
        if !library.canSearch, found?.isEmpty != false {
            VStack(spacing: 12) {
                ProgressView(value: library.indexing ?? 0).tint(Palette.gold)
                Text("Getting the search ready, \(Int((library.indexing ?? 0) * 100))%").font(.subheadline.monospacedDigit()).foregroundStyle(Palette.ink)
                Text("This is done once. Until then, find a hadith by its number, such as “Bukhari 52”.").font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
            }
            .card(padding: 20)
        } else if let found {
            if found.isEmpty {
                ContentUnavailableView.search(text: wanted)
            } else {
                Text(found.count == 100 ? "The best 100 hadith" : "\(found.count) hadith").font(.footnote).foregroundStyle(Palette.muted)
                LazyVStack(spacing: 12) {
                    ForEach(found) { entry in
                        if let chapter = text.chapter(of: entry.id) {
                            NavigationLink { HadithChapterView(spot: HadithSpot(chapter: chapter, hadith: entry.id)) } label: { HadithResult(entry: entry, meaning: meaning) }.buttonStyle(.plain)
                        }
                    }
                }
            }
        } else {
            ProgressView().frame(maxWidth: .infinity).padding(40)
        }
    }
}

/// A book on the shelf: its cover, and under it its name and how many hadith it has.
private struct HadithBookTile: View {
    var book: HadithBook
    @State private var library = HadithLibrary.shared
    @Environment(\.horizontalSizeClass) private var sizeClass

    private var isHere: Bool { library.has(book) }

    var body: some View {
        VStack(spacing: 2) {
            HadithBookCover(book: book).frame(width: sizeClass == .regular ? 100 : 88).padding(.bottom, 6)
            Text(book.short).font(.footnote.weight(.medium)).foregroundStyle(Palette.ink)
            HStack(spacing: 4) {
                Text(book.count.formatted())
                if library.getting[book.id] != nil { ProgressView().controlSize(.mini) } else if !isHere { Image(systemName: "arrow.down.circle") }
            }
            .font(.caption).foregroundStyle(Palette.muted)
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(book.short), \(book.amount)\(isHere ? "" : ", not downloaded yet")")
    }
}

/// A closed book, green for Sihah Sitta and gold for the others, with its number in an eight-pointed star and its Arabic name.
private struct HadithBookCover: View {
    var book: HadithBook
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue

    private static let size = CGSize(width: 84, height: 106)
    private static let green = Color(red: 0.122, green: 0.396, blue: 0.220), gold = Color(red: 0.588, green: 0.412, blue: 0.102)
    private static let line = Color(red: 0.925, green: 0.816, blue: 0.541), cream = Color(red: 1, green: 0.965, blue: 0.863)

    var body: some View {
        // Drawn in points of a cover 84 wide, whatever its size on the screen.
        Canvas { context, size in
            context.scaleBy(x: size.width / Self.size.width, y: size.height / Self.size.height)
            let color = book.isSihahSitta ? Self.green : Self.gold
            context.fill(UnevenRoundedRectangle(topLeadingRadius: 9, bottomLeadingRadius: 9, topTrailingRadius: 3).path(in: CGRect(x: 5, y: 3, width: 74, height: 93)), with: .color(color))
            // The edges of the pages, between the back cover and the front.
            let pages = UnevenRoundedRectangle(topLeadingRadius: 7, bottomLeadingRadius: 7).path(in: CGRect(x: 5, y: 88, width: 74, height: 14))
            context.fill(pages, with: .color(Self.cream))
            context.stroke(pages, with: .color(color), lineWidth: 2)
            context.stroke(Path { for y in [93, 97.5] { $0.move(to: CGPoint(x: 14, y: y)); $0.addLine(to: CGPoint(x: 78, y: y)) } }, with: .color(Self.line), lineWidth: 1)
            context.stroke(Path { $0.move(to: CGPoint(x: 17, y: 3)); $0.addLine(to: CGPoint(x: 17, y: 87)) }, with: .color(.black.opacity(0.22)), lineWidth: 2)

            let square = Path(CGRect(x: -12.5, y: -12.5, width: 25, height: 25))
            for angle in [0.0, .pi / 4] {
                context.stroke(square.applying(CGAffineTransform(translationX: 48, y: 33).rotated(by: angle)), with: .color(Self.line), lineWidth: 1.2)
            }
            context.draw(Text("\(book.id)").font(.system(size: 12.5, weight: .medium)).foregroundStyle(Self.cream), at: CGPoint(x: 48, y: 33))
            context.stroke(Path { for y in [56, 82] { $0.move(to: CGPoint(x: 26, y: y)); $0.addLine(to: CGPoint(x: 70, y: y)) } }, with: .color(Self.line), lineWidth: 0.8)

            // The name fits between the lines, in any of the Arabic fonts.
            let name = context.resolve(Text(book.shortArabic).font(ArabicFont.resolve(arabicFont).font(size: 16)).foregroundStyle(Self.cream))
            let wide = name.measure(in: CGSize(width: 1000, height: 1000)), scale = min(1, 46 / wide.width, 34 / wide.height)
            context.translateBy(x: 48, y: 69)
            context.scaleBy(x: scale, y: scale)
            context.draw(name, at: .zero)
        }
        .aspectRatio(Self.size, contentMode: .fit)
    }
}

/// A hadith in a list: where it is, its grade and its first lines.
struct HadithResult: View {
    var entry: HadithEntry
    var meaning: DuaMeaning

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(entry.name).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                Spacer()
                HadithGrade(entry: entry)
            }
            if meaning == .urdu, let urdu = entry.hadith.ur {
                UrduText(urdu, size: .small).lineLimit(3).multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, .rightToLeft)
            } else {
                Text(entry.hadith.en.isEmpty ? entry.hadith.ar : entry.hadith.en).font(.subheadline).lineLimit(3)
            }
        }
        .foregroundStyle(Palette.ink)
        .card(padding: 14, radius: 18)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

/// An Arabic or Urdu name beside an English one.
private struct HadithName: View {
    var name: String
    init(_ name: String) { self.name = name }
    var body: some View { UrduText(name, size: .small).foregroundStyle(Palette.green).lineLimit(1).environment(\.layoutDirection, .rightToLeft) }
}

struct HadithGrade: View {
    var entry: HadithEntry

    var body: some View {
        if let strength = entry.hadith.k {
            Badge(text: strength.name, tint: tint(strength))
        } else if !entry.book.isSihahSitta, entry.book.slug != "hisn" {
            Badge(text: entry.hadith.g == nil ? "Not graded" : "See grade", tint: Palette.muted)
        }
    }

    private func tint(_ strength: FullHadith.Strength) -> Color {
        switch strength {
        case .sahih: Palette.green
        case .hasan: Palette.goldDeep
        case .weak: .orange
        case .fabricated: .red
        }
    }
}

// MARK: - A book

struct HadithBookView: View {
    let book: HadithBook
    @State private var library = HadithLibrary.shared
    @AppStorage(lastKey) private var last = 0

    var body: some View {
        let chapters = library.text?.chapters(of: book) ?? [], current = library.text?.chapter(of: last)?.id
        ScrollView {
            LazyVStack(spacing: 10) {
                HeroCard {
                    HStack {
                        Text(book.en).font(.title3.weight(.semibold))
                        Spacer(minLength: 8)
                        UrduText(book.ur, size: .title).lineLimit(1)
                    }
                    Text(chapters.isEmpty ? "\(book.amount)" : "\(chapters.count) chapters · \(book.amount)").font(.footnote).opacity(0.8)
                }
                .accessibilityElement(children: .combine)
                if chapters.isEmpty { loader }
                ForEach(chapters) { chapter in
                    NavigationLink { HadithChapterView(spot: HadithSpot(chapter: chapter)) } label: { row(chapter, isCurrent: last > 0 && chapter.id == current) }.buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .readableWidth()
        }
        .dauraScreen(readable: false)
        .navigationTitle(book.short)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { library.get(book) }
    }

    /// While a book that is a file of its own is on its way.
    private var loader: some View {
        VStack(spacing: 14) {
            if let error = library.failed[book.id] {
                Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundStyle(Palette.goldDeep).accessibilityHidden(true)
                Text(error).font(.subheadline).foregroundStyle(Palette.ink).multilineTextAlignment(.center)
                Button("Try Again") { library.get(book) }.primaryActionStyle()
            } else {
                ProgressView().controlSize(.large).tint(Palette.gold)
                Text("Downloading this book").font(.headline).foregroundStyle(Palette.ink)
                Text("\((book.file?.bytes ?? 0).formatted(.byteCount(style: .file))), only once. After this it opens without internet.")
                    .font(.footnote).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
        .card(padding: 20)
        .accessibilityElement(children: library.failed[book.id] == nil ? .combine : .contain)
    }

    private func row(_ chapter: HadithChapter, isCurrent: Bool) -> some View {
        HStack(spacing: 14) {
            Group { if Int(chapter.number) == nil { Image(systemName: "text.book.closed") } else { Text(chapter.number).monospacedDigit() } }
                .font(.subheadline.weight(.semibold)).foregroundStyle(isCurrent ? .white : Palette.goldDeep)
                .frame(minWidth: 40, minHeight: 40)
                .background(isCurrent ? AnyShapeStyle(Palette.gold.gradient) : AnyShapeStyle(Palette.gold.opacity(0.14)), in: RoundedRectangle(cornerRadius: 12))
            VStack(alignment: .leading, spacing: 4) {
                Text(chapter.en).font(.body.weight(.medium)).foregroundStyle(Palette.ink).multilineTextAlignment(.leading)
                HStack {
                    Text("\(chapter.count) \(book.slug == "hisn" ? (chapter.count == 1 ? "dua" : "duas") : "hadith") · \(chapter.span)").font(.footnote).foregroundStyle(Palette.muted)
                    Spacer(minLength: 8)
                    Text(chapter.ar).arabicFont(size: 17).foregroundStyle(Palette.green).lineLimit(1).minimumScaleFactor(0.7)
                }
            }
            Chevron()
        }
        .card(padding: 14, radius: 18)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

// MARK: - A chapter

struct HadithChapterView: View {
    let spot: HadithSpot
    @State private var entries: [HadithEntry]?
    @State private var top: Int?
    @State private var library = HadithLibrary.shared
    @AppStorage(lastKey) private var last = 0
    @AppStorage(LearnBook.hadith.meaning) private var meaning: DuaMeaning = .standard

    var body: some View {
        ScrollView {
            if let entries {
                LazyVStack(alignment: .leading, spacing: 14) {
                    ForEach(entries) { entry in
                        // The heading once, over the first hadith under it.
                        HadithCard(entry: entry, meaning: meaning, showsHeading: entry.id == entries.first?.id || entries[entry.id - entries[0].id - 1].hadith.ce != entry.hadith.ce)
                    }
                }
                .scrollTargetLayout()
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .readableWidth()
            } else {
                ProgressView().controlSize(.large).padding(.top, 120)
            }
        }
        .scrollPosition(id: $top, anchor: .top)
        .overlay { if entries?.isEmpty == true { ContentUnavailableView("This chapter could not be opened", systemImage: "book.closed") } }
        .dauraScreen(readable: false)
        .navigationTitle(spot.chapter.en)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Menu {
                    Section("Meanings") {
                        Toggle("English", isOn: Binding(get: { meaning != .urdu }, set: { _ in meaning = .english }))
                        Toggle("Urdu (اردو)", isOn: Binding(get: { meaning == .urdu }, set: { _ in meaning = .urdu }))
                    }
                } label: { Label("More", systemImage: "ellipsis") }
            }
        }
        .task {
            guard entries == nil, let text = library.text else { return }
            let chapter = spot.chapter
            entries = await Task.detached(priority: .userInitiated) { text.entries(in: chapter) }.value
            guard let start = spot.hadith ?? entries?.first?.id else { return }
            last = start
            // Once the list is laid out.
            try? await Task.sleep(for: .milliseconds(50))
            top = start
        }
        .onChange(of: top) { if let top { last = top } }
    }
}

private struct HadithCard: View {
    var entry: HadithEntry
    var meaning: DuaMeaning
    var showsHeading: Bool
    @State private var showsGrades = false
    @State private var sharing: SharePiece?

    private var hadith: FullHadith { entry.hadith }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if showsHeading, let heading = hadith.ce ?? hadith.ca {
                Text(heading).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                    .fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4).padding(.top, 6)
                    .accessibilityAddTraits(.isHeader)
            }
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    Text(entry.name).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.goldDeep)
                    Spacer()
                    HadithGrade(entry: entry)
                    Menu {
                        Button { UIPasteboard.general.string = shared } label: { Label("Copy", systemImage: "doc.on.doc") }
                        Button { sharing = .hadith(entry, meaning: meaning) } label: { Label("Share", systemImage: "square.and.arrow.up") }
                    } label: {
                        Image(systemName: "ellipsis").foregroundStyle(Palette.muted).frame(width: 44, height: 32).contentShape(Rectangle())
                    }
                    .accessibilityLabel("Copy or share \(entry.name)")
                    .sharePreview($sharing)
                }
                if !hadith.ar.isEmpty { ArabicVerseText(hadith.ar, size: 23, relativeTo: .title3).foregroundStyle(Palette.ink) }
                Divider()
                if meaning == .urdu, let urdu = hadith.ur {
                    UrduText(urdu, size: .text).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, .rightToLeft)
                        .foregroundStyle(Palette.ink)
                    if let source = hadith.us { Text("Urdu: \(source)").font(.footnote).foregroundStyle(Palette.muted) }
                } else {
                    if meaning == .urdu { Text("No Urdu for this hadith yet.").font(.footnote).foregroundStyle(Palette.muted) }
                    Text(hadith.en.isEmpty ? "No English for this hadith." : hadith.en).foregroundStyle(hadith.en.isEmpty ? Palette.muted : Palette.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if let grades = hadith.g, !grades.isEmpty {
                    DisclosureGroup(isExpanded: $showsGrades) {
                        VStack(alignment: .leading, spacing: 4) {
                            ForEach(grades, id: \.self) { grade in Text("\(grade[1]): \(grade[0])").frame(maxWidth: .infinity, alignment: .leading) }
                        }
                        .padding(.top, 6)
                    } label: { Text("\(grades[0][1]), by \(grades[0][0])") }
                        .font(.footnote).foregroundStyle(Palette.muted).tint(Palette.muted)
                }
            }
            .card(padding: 16, radius: 18)
        }
    }

    private var shared: String {
        let text = meaning == .urdu ? hadith.ur ?? hadith.en : hadith.en
        let source = meaning == .urdu && hadith.ur != nil ? hadith.us.map { "\nUrdu: \($0)" } ?? "" : ""
        let grade = hadith.g?.first.map { " (\($0[1]), \($0[0]))" } ?? ""
        return [hadith.ar, text, "— \(entry.name)\(grade)\(source)"].filter { !$0.isEmpty }.joined(separator: "\n\n")
    }
}
