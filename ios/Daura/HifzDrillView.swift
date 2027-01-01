import AVFAudio
import ReciteEngine
import SwiftUI

/// Hifz in the car, on the phone: how often each ayah comes, whether it listens, and how the drills went.
struct HifzDrillView: View {
    @AppStorage(HifzDrill.timesKey) private var times = HifzDrillPlan.standardTimes
    @AppStorage(HifzDrillEar.key) private var listens = true
    @State private var ready = HifzDrillEar.isReady
    @State private var refused = false

    private var log: HifzDrillLog { .shared }
    private var speech: ReciteModel { .shared }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                settings
                if log.records.isEmpty {
                    Text("After a drill, how each word went is listed here.")
                        .font(.subheadline).foregroundStyle(Palette.muted).multilineTextAlignment(.center).padding()
                }
                ForEach(log.records) { record in
                    NavigationLink { HifzDrillRecordView(record: record) } label: { row(record) }
                        .buttonStyle(.plain)
                        .contextMenu { Button("Delete", systemImage: "trash", role: .destructive) { log.delete(record.id) } }
                }
            }
            .padding(.horizontal)
            .padding(.bottom, 24)
        }
        .dauraScreen(readable: true)
        .navigationTitle("Hifz in the Car")
        .navigationBarTitleDisplayMode(.inline)
        .task { await MushafModel.shared.loadText() }
        .onChange(of: speech.ready) { ready = HifzDrillEar.isReady }
    }

    private var settings: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Say “Hey Siri, Hifz in Daura”, or tap Hifz on the car's screen. The reciter recites each ayah you chose, then it is your turn.")
                .font(.subheadline).foregroundStyle(Palette.muted)
            Stepper(value: $times, in: 1...20) {
                Text(times == 1 ? "1 turn for each ayah" : "\(times) turns for each ayah").font(.subheadline.monospacedDigit())
            }
            Divider()
            Toggle("Listen to me", isOn: $listens).font(.subheadline).tint(Palette.green)
            Text("The iPhone's microphone hears your turns and keeps how each word went, here on your iPhone. It never stops the drill, and your voice is not kept.")
                .font(.caption).foregroundStyle(Palette.muted)
            if listens, !ready { setUp }
        }
        .card(padding: 14)
    }

    /// What listening still needs. Not asked for in the car, where nobody can answer.
    @ViewBuilder private var setUp: some View {
        if let progress = speech.progress {
            ProgressView(value: progress) { Text("Downloading the speech checker…").font(.caption) }.tint(Palette.green)
        } else {
            Button("Set Up Listening") {
                Task {
                    refused = !(await AVAudioApplication.requestRecordPermission())
                    if !refused { speech.download() }
                    ready = HifzDrillEar.isReady
                }
            }
            .buttonStyle(.borderedProminent)
            .tint(Palette.green)
            if let problem = refused ? "Microphone access is off. Allow it in Settings." : speech.error {
                Text(problem).font(.caption).foregroundStyle(.red)
            }
        }
    }

    private func row(_ record: HifzDrillRecord) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 3) {
                Text("\(HifzDrillRecordView.name(record)) · \(HifzDrillRecordView.ayat(record))").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink)
                Text(record.date.formatted(date: .abbreviated, time: .shortened)).font(.caption).foregroundStyle(Palette.muted)
            }
            Spacer(minLength: 8)
            Text(HifzDrillRecordView.percent(record)).font(.headline.monospacedDigit()).foregroundStyle(PracticeSummaryCard.color(record.score))
            Image(systemName: "chevron.right").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
        }
        .contentShape(Rectangle())
        .card(padding: 14)
    }
}

/// One drill, with the words of every turn.
private struct HifzDrillRecordView: View {
    let record: HifzDrillRecord
    @AppStorage(ArabicFont.storageKey) private var arabicFont = ArabicFont.standard.rawValue
    @State private var words: [[String]] = []

    static func name(_ record: HifzDrillRecord) -> String {
        MushafModel.shared.text?.chapter(record.surah)?.name ?? "Surah \(record.surah)"
    }

    static func ayat(_ record: HifzDrillRecord) -> String {
        "\(record.ayat.count == 1 ? "Ayah" : "Ayat") \(AyahPicker.ranges(record.ayat))"
    }

    static func percent(_ record: HifzDrillRecord) -> String {
        record.score.formatted(.percent.precision(.fractionLength(0)).rounded(rule: .down))
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if words.isEmpty {
                    ProgressView().padding(30)
                } else {
                    PracticeSummaryCard(report: report, share: { report }, hasRecording: false, showsShare: false)
                }
            }
            .padding(.horizontal)
            .padding(.bottom, 24)
        }
        .dauraScreen(readable: true)
        .navigationTitle(Self.name(record))
        .navigationBarTitleDisplayMode(.inline)
        .task { words = (try? await RecitationChecker.surah(record.surah).ayat) ?? [] }
    }

    private var report: PracticeReport {
        let rows = record.turns.enumerated().compactMap { index, turn -> PracticeReport.Ayah? in
            guard words.indices.contains(turn.ayah - 1) else { return nil }
            return .init(id: index, number: turn.ayah, note: "Turn \(turn.round) of \(record.times)",
                         words: MushafModel.shared.spelled(words[turn.ayah - 1], surah: record.surah, ayah: turn.ayah, font: arabicFont), levels: turn.marks)
        }
        return PracticeReport(
            title: "Hifz in the Car", surah: Self.name(record), ayat: Self.ayat(record), date: record.date, score: Self.percent(record), ratio: record.score,
            headline: record.turns.count == 1 ? "1 turn heard" : "\(record.turns.count) turns heard",
            tallies: [.init(count: record.count(.ok) + record.count(.tip), title: "correct", color: Palette.green),
                      .init(count: record.count(.maybe), title: "to improve", color: Palette.goldDeep),
                      .init(count: record.count(.likely), title: "missed", color: .red)],
            rows: rows)
    }
}
