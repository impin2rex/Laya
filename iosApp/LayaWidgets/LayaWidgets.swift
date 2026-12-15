import ActivityKit
import SwiftUI
import WidgetKit

/// The home-screen widgets, as Android's four: Now playing 2×2 and 4×2 (one widget, small and medium, as Android's
/// two providers are one widget at two sizes), 4×1, and Now playing + Liked 4×2.
@main
struct LayaWidgetBundle: WidgetBundle {
    var body: some Widget {
        NowPlayingWidget()
        PillWidget()
        LibraryWidget()
        if #available(iOS 18.0, *) {
            RecognizeControl()
            PlaybackControl()
            PreviewControl()
        }
        RecognitionLiveActivity()
    }
}

/// Control Center's "Recognize Music" button: opens Laya listening (see LayaRecognizeIntent).
@available(iOS 18.0, *)
struct RecognizeControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "com.music.laya.recognize") {
            ControlWidgetButton(action: LayaRecognizeIntent()) {
                Label("Recognize Music", image: "laya_logo")
            }
        }
        .displayName("Recognize Music")
        .description("Identify the song playing around you with Laya.")
    }
}

/// Control Center's play/pause (#96): resumes or pauses Laya with the song's title on it, as Android's tile.
@available(iOS 18.0, *)
struct PlaybackControl: ControlWidget {
    struct State { var playing: Bool; var title: String }

    struct Provider: ControlValueProvider {
        var previewValue: State { State(playing: false, title: "Laya") }
        func currentValue() async throws -> State {
            let s = LayaWidgetStore.load()
            return State(playing: s.isPlaying, title: s.hasTrack ? s.title : "Laya")
        }
    }

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: LayaWidgetStore.playbackControlKind, provider: Provider()) { state in
            ControlWidgetToggle(isOn: state.playing, action: LayaPlaybackToggleIntent()) {
                Label(state.title, systemImage: state.playing ? "pause.fill" : "play.fill")
            } valueLabel: { isOn in
                Text(isOn ? "Playing" : "Paused")
            }
        }
        .displayName("Play or Pause")
        .description("Resume or pause Laya without opening it.")
    }
}

/// Control Center's "Preview" button: opens Laya's feed of song previews (see LayaOpenPreviewIntent).
@available(iOS 18.0, *)
struct PreviewControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "com.music.laya.preview") {
            ControlWidgetButton(action: LayaOpenPreviewIntent()) {
                Label("Preview", image: "ic_preview")
            }
        }
        .displayName("Preview")
        .description("Open Laya's feed of song previews.")
    }
}

/// Music recognition while Laya listens in the background: the mark, "Listening…" / "Identifying…", and Cancel.
/// Tapping it goes back to Laya's Recognize page. Started by the app; see LayaRecognitionAttributes.
struct RecognitionLiveActivity: Widget {
    private static let open = URL(string: "laya://widget/recognize_open")

    var body: some WidgetConfiguration {
        ActivityConfiguration(for: LayaRecognitionAttributes.self) { context in
            HStack(spacing: 14) {
                Image("laya_logo")
                    .font(.title)
                    .foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 2) {
                    Text(context.state.title).font(.headline).foregroundStyle(.white)
                    Text(context.state.subtitle).font(.subheadline).foregroundStyle(.white.opacity(0.7))
                }
                Spacer()
                Image(systemName: "waveform")
                    .font(.title3)
                    .foregroundStyle(.white)
                    .symbolEffect(.variableColor.iterative)
                Button(intent: LayaCancelRecognitionIntent()) {
                    Image(systemName: "xmark")
                }
                .buttonStyle(.bordered)
                .buttonBorderShape(.circle)
                .tint(.white)
            }
            .padding(16)
            .activityBackgroundTint(.black.opacity(0.75))
            .activitySystemActionForegroundColor(.white)
            .widgetURL(Self.open)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image("laya_logo").font(.title2).padding(.leading, 6)
                }
                DynamicIslandExpandedRegion(.center) {
                    VStack(spacing: 2) {
                        Text(context.state.title).font(.headline)
                        Text(context.state.subtitle).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Button(intent: LayaCancelRecognitionIntent()) {
                        Image(systemName: "xmark")
                    }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.circle)
                }
            } compactLeading: {
                Image("laya_logo")
            } compactTrailing: {
                Image(systemName: "waveform").symbolEffect(.variableColor.iterative)
            } minimal: {
                Image("laya_logo")
            }
            .widgetURL(Self.open)
        }
    }
}

struct LayaEntry: TimelineEntry {
    let date = Date()
    let snapshot: LayaWidgetSnapshot
    let size: CGSize
    /// The finished picture for the widget's face: the banded cover, or the blurred body.
    let face: UIImage?
    let art: UIImage?
    let tiles: [UIImage?]
}

enum Face { case media(band: CGFloat), body }

/// Reads the snapshot the app wrote and draws this widget's pictures at its size. One entry, never refreshed on a
/// schedule: the app reloads the timelines whenever what they show changes (LayaWidgetStore.save).
struct LayaProvider: TimelineProvider {
    let face: (WidgetFamily) -> Face
    var wantsTiles = false

    func placeholder(in context: Context) -> LayaEntry {
        entry(LayaWidgetSnapshot(mediaId: "", title: String(localized: "Song title"), artist: String(localized: "Artist"), hasPrevious: true, hasNext: true), context, images: false)
    }

    func getSnapshot(in context: Context, completion: @escaping (LayaEntry) -> Void) {
        let s = LayaWidgetStore.load()
        completion(s.hasTrack || !context.isPreview ? entry(s, context, images: true) : placeholder(in: context))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<LayaEntry>) -> Void) {
        completion(Timeline(entries: [entry(LayaWidgetStore.load(), context, images: true)], policy: .never))
    }

    private func entry(_ s: LayaWidgetSnapshot, _ context: Context, images: Bool) -> LayaEntry {
        let size = context.displaySize
        let art = images ? image(s.art, maxPx: 720) : nil
        // 2×, not the screen's 3×: WidgetKit silently drops an image it finds too large, and the extension has
        // ~30 MB for the blur's intermediates. MediaWidget's MAX_BITMAP_PX bound on top; at phone sizes it never binds.
        let scale = min(2, 1200 / max(size.width, size.height, 1))
        let faceImage: UIImage?
        switch face(context.family) {
        case .media(let band): faceImage = WidgetArt.media(cover: art, size: size, band: band, scale: scale)
        case .body: faceImage = WidgetArt.body(cover: art, size: size, scale: scale)
        }
        let tiles = wantsTiles && images ? s.liked.map { image($0.art, maxPx: 240) } : []
        return LayaEntry(snapshot: s, size: size, face: faceImage, art: art, tiles: tiles)
    }

    /// A picture the app saved, decoded no larger than [maxPx] (the extension has little memory to spare).
    private func image(_ name: String?, maxPx: CGFloat) -> UIImage? {
        guard let url = LayaWidgetStore.fileURL(name), let img = UIImage(contentsOfFile: url.path) else { return nil }
        let longest = max(img.size.width * img.scale, img.size.height * img.scale)
        guard longest > maxPx else { return img }
        let k = maxPx / longest
        let target = CGSize(width: img.size.width * img.scale * k, height: img.size.height * img.scale * k)
        let format = UIGraphicsImageRendererFormat(); format.scale = 1
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in img.draw(in: CGRect(origin: .zero, size: target)) }
    }
}

// MARK: - Widgets

struct NowPlayingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "LayaNowPlaying", provider: LayaProvider(face: { family in
            .media(band: family == .systemSmall ? 66 : 60) // widget_band_compact / widget_band_wide
        })) { e in
            Group {
                if e.size.width >= 215 { WideMediaView(s: e.snapshot, art: e.face) } // WIDE_LAYOUT_MIN_DP
                else { CompactMediaView(s: e.snapshot, art: e.face) }
            }
            .layaWidgetBackground(Color.black)
            .widgetURL(openPlayerURL)
        }
        .configurationDisplayName("Now playing")
        .description("Album art with the track and playback controls.")
        .supportedFamilies([.systemSmall, .systemMedium])
        .layaFullBleed()
    }
}

struct PillWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "LayaNowPlayingPill", provider: LayaProvider(face: { _ in .body })) { e in
            PillView(s: e.snapshot, disc: e.art, scale: PillView.scale(for: e.size))
                .layaWidgetBackground(faceView(e.face))
                .widgetURL(openPlayerURL)
        }
        .configurationDisplayName("Now playing 4×1")
        .description("The track with Like, Shuffle and playback controls, in a single row.")
        .supportedFamilies([.systemMedium])
        .layaFullBleed()
    }
}

struct LibraryWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "LayaNowPlayingLibrary", provider: LayaProvider(face: { _ in .body }, wantsTiles: true)) { e in
            LibraryView(s: e.snapshot, art: e.art, tiles: e.tiles, size: e.size)
                .layaWidgetBackground(faceView(e.face))
                .widgetURL(openPlayerURL)
        }
        .configurationDisplayName("Now playing + Liked")
        .description("The track and playback controls, with your liked songs underneath.")
        .supportedFamilies([.systemMedium])
        .layaFullBleed()
    }
}

@ViewBuilder private func faceView(_ face: UIImage?) -> some View {
    if let face { Image(uiImage: face).resizable() } else { placeholderGradient }
}

extension View {
    /// Declared as the widget's background: what the system dims and tints on the Home Screen.
    func layaWidgetBackground<B: View>(_ background: B) -> some View {
        containerBackground(for: .widget) { background }
    }
}

extension WidgetConfiguration {
    /// The pictures run to the tile's edges, as Android's do, rather than inside the system's margins.
    func layaFullBleed() -> some WidgetConfiguration { contentMarginsDisabled() }
}
