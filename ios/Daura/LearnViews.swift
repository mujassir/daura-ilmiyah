import SwiftUI
import UIKit

struct LearnHubView: View {
    @Environment(AppModel.self) private var model
    @State private var arabic = ArabicStore.shared
    /// What a shared link opened.
    @State private var opening: ArabicHomeView.Opening?
    @State private var showArabic = false

    var body: some View {
        List {
            let places = ChildStore.shared.places
            if places.contains(.qaida) {
                Section {
                    NavigationLink { QaidaHomeView() } label: {
                        HStack(spacing: 14) {
                            Text("أ ب ت")
                                .arabicFont(size: 23, relativeTo: .title2)
                                .foregroundStyle(Palette.goldDeep)
                                .frame(width: 76, height: 64)
                                .background(Palette.gold.opacity(0.14), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                                .accessibilityHidden(true)
                            VStack(alignment: .leading, spacing: 5) {
                                HStack(alignment: .firstTextBaseline, spacing: 8) {
                                    Text("Noorani Qaida").font(.headline)
                                    SupportTitle(section: .qaida, font: .body.weight(.medium))
                                }
                            }
                        }
                        .padding(.vertical, 6)
                    }
                } header: {
                    Text("Start here")
                } footer: {
                    Text("Learn to read Arabic letter by letter, with a recitation for every line.")
                }
            }

            if places.contains(where: { $0 != .qaida }) {
                Section("Qur'an") {
                    if places.contains(.nazra) {
                        NavigationLink { NazraView() } label: {
                            FeatureRow(title: "Nazra Quran", section: .nazra, subtitle: "Practice Tilawat: listen, repeat and improve", symbol: "mic.fill", tint: .red)
                        }
                    }
                    if places.contains(.hifz) {
                        NavigationLink { HifzView() } label: {
                            FeatureRow(title: "Practice Hifz", section: .hifz, subtitle: "Recite from memory and check each word", symbol: "brain.head.profile.fill", tint: .purple)
                        }
                    }
                }
            }

            if ArabicStore.isShown {
                Section("Arabic language") {
                    NavigationLink { ArabicHomeView() } label: {
                        FeatureRow(title: "Learn Arabic", section: .arabic, subtitle: "Four books of dialogues, words and quizzes", symbol: "character.bubble.fill", tint: .indigo)
                    }
                }
            }

            // A child's Learn is their lessons only.
            if !Family.isChildDevice {
                Section("Prayer and Sunnah") {
                    NavigationLink { LearnDuaView() } label: {
                        FeatureRow(title: "Duas", section: .duas, subtitle: "Daily duas with sound, meaning and source", symbol: "hands.and.sparkles.fill", tint: .teal)
                    }
                    NavigationLink { SalahView() } label: {
                        FeatureRow(title: "Learn Salah", section: .salah, subtitle: "The prayer step by step", symbol: "figure.stand", tint: .orange)
                    }
                }
                Section("Heart and character") {
                    NavigationLink { TazkiyahView() } label: {
                        FeatureRow(title: "Self Tazkiyah", section: .tazkiyah, subtitle: "Private: look at yourself, repent and improve", symbol: "heart.text.square.fill", tint: .pink)
                    }
                }
            }

            // Without a quiz to tell of there is no empty row.
            if QuizCard.isShown {
                Section { QuizCard().listRowInsets(EdgeInsets()).listRowBackground(Color.clear).listRowSeparator(.hidden) }
            }
        }
        .listStyle(.insetGrouped)
        .followsQuiz()
        .dauraScreen()
        .navigationTitle("Learn")
        .navigationDestination(item: $opening) { ArabicLessonView(place: $0.place, part: $0.part) }
        .navigationDestination(isPresented: $showArabic) { ArabicHomeView() }
        .onChange(of: arabic.asked, initial: true) { _, asked in
            guard let asked else { return }
            arabic.asked = nil
            if let place = asked.place { opening = .init(place: place, part: .dialogue) } else { showArabic = true }
        }
        .toolbar { if Profiles.shared.isOn { ToolbarItem(placement: .primaryAction) { SwitchProfileButton() } } }
    }
}
