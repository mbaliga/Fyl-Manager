import SwiftUI
import FylzKit

/// The colours of the Android app (ui/theme/FylzTheme.kt).
extension Color {
    static let ground = Color(light: 0xFDFEFD, dark: 0x0E1110)
    static let raised = Color(light: 0xFFFFFF, dark: 0x1F2422)
    static let field = Color(light: 0xEDF0ED, dark: 0x2A302D)
    static let ink = Color(light: 0x151A17, dark: 0xE8ECE9)
    static let quiet = Color(light: 0x626B66, dark: 0x98A19C)
    static let moss = Color(light: 0x315F49, dark: 0x9BD3B3)
    static let onMoss = Color(light: 0xFFFFFF, dark: 0x0C2318)
    static let folderFill = Color(light: 0x4F8469, dark: 0x7FB698)
    static let bad = Color(light: 0xA63A2A, dark: 0xFFB4A8)

    init(light: UInt32, dark: UInt32) {
        func colour(_ hex: UInt32) -> UIColor {
            UIColor(red: CGFloat(hex >> 16 & 0xFF) / 255, green: CGFloat(hex >> 8 & 0xFF) / 255,
                    blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
        }
        self.init(uiColor: UIColor { $0.userInterfaceStyle == .dark ? colour(dark) : colour(light) })
    }
}

struct FileIcon: View {
    let item: Item

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 21, weight: .light))
            .foregroundStyle(item.folder ? Color.folderFill : Color.quiet)
            .frame(width: 34)
            .accessibilityHidden(true)
    }

    private var symbol: String {
        if item.folder { return "folder.fill" }
        if item.link { return "link" }
        switch item.kind {
        case "image": return "photo"
        case "video": return "film"
        case "audio": return "music.note"
        case "archive": return "archivebox"
        case "text": return "doc.text"
        case "pdf", "document": return "doc.richtext"
        case "font": return "textformat"
        case "app": return "app"
        default: return "doc"
        }
    }
}

struct ItemRow: View {
    let item: Item

    var body: some View {
        HStack(spacing: 14) {
            FileIcon(item: item)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(item.name).lineLimit(1).truncationMode(.middle).foregroundStyle(Color.ink)
                    if item.encrypted == true {
                        Image(systemName: "lock").font(.caption2).foregroundStyle(Color.quiet)
                            .accessibilityLabel("Has a password")
                    }
                }
                if !detail.isEmpty {
                    Text(detail).font(.footnote).foregroundStyle(Color.quiet)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 7)
        .contentShape(Rectangle())
    }

    private var detail: String {
        var parts: [String] = []
        if !item.folder {
            parts.append(ByteCountFormatter.string(fromByteCount: Int64(clamping: item.size), countStyle: .file))
        }
        if let date = item.date { parts.append(date.formatted(date: .abbreviated, time: .omitted)) }
        return parts.joined(separator: "  \u{00B7}  ")
    }
}

struct Capsules: ButtonStyle {
    var primary = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.body.weight(.medium))
            .padding(.horizontal, 22)
            .frame(minHeight: 48)
            .background(primary ? Color.moss : Color.field, in: Capsule())
            .foregroundStyle(primary ? Color.onMoss : Color.ink)
            .opacity(configuration.isPressed ? 0.75 : 1)
    }
}

/// Work in hand and what came of it, floating over the foot of the screen.
struct Status: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        VStack(spacing: 8) {
            if let busy = model.busy {
                HStack(spacing: 14) {
                    if let fraction = busy.fraction {
                        ProgressView(value: fraction).tint(Color.ground).frame(maxWidth: 160)
                    } else {
                        ProgressView().tint(Color.ground)
                    }
                    Text(busy.text)
                    Button { model.stop() } label: { Image(systemName: "xmark") }
                        .accessibilityLabel("Stop")
                }
                .modifier(Bubble(colour: .ink))
            }
            if let notice = model.notice {
                HStack(spacing: 16) {
                    Text(notice.text).fixedSize(horizontal: false, vertical: true)
                    if let path = notice.show {
                        Button("Show") {
                            model.notice = nil
                            model.show(path)
                        }
                        .fontWeight(.semibold)
                    }
                }
                .modifier(Bubble(colour: notice.bad ? .bad : .ink))
                .onTapGesture { model.notice = nil }
                .task(id: notice.id) {
                    try? await Task.sleep(nanoseconds: notice.bad ? 7_000_000_000 : 4_500_000_000)
                    if model.notice?.id == notice.id { model.notice = nil }
                }
            }
        }
        .padding(.horizontal, 20)
        .padding(.bottom, 8)
        .animation(.easeOut(duration: 0.2), value: model.busy != nil)
        .animation(.easeOut(duration: 0.2), value: model.notice)
    }

    private struct Bubble: ViewModifier {
        let colour: Color
        func body(content: Content) -> some View {
            content
                .foregroundStyle(Color.ground)
                .padding(.horizontal, 22)
                .padding(.vertical, 14)
                .background(colour, in: RoundedRectangle(cornerRadius: 26, style: .continuous))
                .transition(.opacity)
        }
    }
}
