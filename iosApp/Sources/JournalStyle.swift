import AVFoundation
import SwiftUI
import WatermarkShared

enum JournalStyle {
    static let colors: [Color] = [0xffda47, 0x82bfff, 0x71dec3, 0xff9c79, 0xc6a6ff, 0xff9ebc].map {
        (hex: Int) in
        Color(
            red: Double(hex >> 16) / 255, green: Double((hex >> 8) & 255) / 255, blue: Double(hex & 255) / 255
        )
    }
    static let names = ["明亮黄", "晴空蓝", "薄荷绿", "日落橙", "雾紫", "樱粉"]
    static let paper = Color(
        uiColor: UIColor {
            $0.userInterfaceStyle == .dark
                ? UIColor(white: 0.07, alpha: 1)
                : UIColor(red: 244 / 255, green: 245 / 255, blue: 246 / 255, alpha: 1)
        })
    static let card = Color(
        uiColor: UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.16, alpha: 1) : .white })
    static func accent(_ index: Int) -> Color { colors.indices.contains(index) ? colors[index] : colors[0] }
}
struct JournalRow: View {
    let icon: String
    let name: String
    let note: String
    @AppStorage("theme.accent") var color = 0
    init(_ icon: String, _ name: String, _ note: String = "") {
        self.icon = icon
        self.name = name
        self.note = note
    }
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon).frame(width: 36, height: 36).background(
                JournalStyle.accent(color).opacity(0.14), in: RoundedRectangle(cornerRadius: 12))
            VStack(alignment: .leading, spacing: 4) {
                Text(name).font(.system(size: 15, weight: .semibold))
                if !note.isEmpty { Text(note).font(.caption).foregroundStyle(.secondary) }
            }
            Spacer()
        }.foregroundStyle(.primary).contentShape(Rectangle())
    }
}
struct Sample: View {
    let preset: PersonalPreset
    var example = false
    var visible = true
    private var sample: Stamp {
        var item = preset
        if example {
            item.values = [
                "photographer": "记录人员", "asset": "设备 A-01", "project": "今日工作任务", "place": "沿途风景",
                "note": "记录值得留住的瞬间", "team": "现场团队", "status": "检查情况待填写", "address": "示例地点 · 城市现场",
            ]
            switch item.template.layout.style {
            case .construction:
                item.values["project"] = "示例建设工程"
                item.values["company"] = "建设工程有限公司"
            case .property:
                item.values["project"] = "阳光社区 · 2 号楼"
                item.values["status"] = "记录已完成"
            case .safety:
                item.values["place"] = "设备间 · 配电区域"
                item.values["status"] = "记录已完成"
            case .delivery:
                item.values["asset"] = "现场材料 · 配送记录"
                item.values["status"] = "记录已完成"
            case .minimal: item.values["place"] = "生活里的小美好"
            default: break
            }
            item.extras = []
            item.hidden = []
        }
        return item.stamp(time: Date.now.formatted(), location: "")
    }
    var body: some View {
        GeometryReader { geo in
            let index = Int(preset.template.layout.style.ordinal)
            let file = [
                "site_preview", "scene_2", "scene_3", "scene_1", "scene_5", "scene_4", "scene_0", "scene_6",
                "scene_7",
            ][index]
            ZStack(alignment: .bottomLeading) {
                if let url = Bundle.main.url(forResource: file, withExtension: "webp"),
                    let image = UIImage(contentsOfFile: url.path)
                {
                    Image(uiImage: image).resizable().scaledToFill().frame(
                        width: geo.size.width, height: geo.size.height
                    ).clipped()
                }
                if visible && geo.size.width > 1 && geo.size.height > 1 {
                    Image(uiImage: PhotoStamp.sample(sample, size: geo.size)).resizable().frame(
                        width: geo.size.width, height: geo.size.height)
                }
            }.frame(width: geo.size.width, height: geo.size.height, alignment: .bottomLeading)
        }.clipped()
    }
}
struct TemplateGrid: View {
    @Binding var library: PersonalLibrary
    @Environment(\.dismiss) var dismiss
    @State private var category = 0
    @State private var chosen: PersonalPreset?
    var body: some View {
        VStack {
            Picker("分类", selection: $category) {
                ForEach(Array(["全部", "工程现场", "工作记录", "生活旅行"].enumerated()), id: \.offset) { i, s in
                    Text(s).tag(i)
                }
            }.pickerStyle(.segmented)
            ScrollView {
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    ForEach(WatermarkEditor.shared.templates, id: \.id) { t in
                        if category == 0 || category == Int(t.category.ordinal) + 1 {
                            let title = WatermarkEditor.shared.label(index: t.nameRes)
                            let p =
                                library.presets.first(where: { $0.templateID == t.id })
                                ?? PersonalPreset(title: title, templateID: t.id)
                            Button {
                                chosen = p
                            } label: {
                                VStack(spacing: 0) {
                                    Sample(preset: p, example: true).aspectRatio(1.18, contentMode: .fit)
                                    HStack {
                                        Text(title).font(.subheadline.bold())
                                        Spacer()
                                        Image(
                                            systemName: library.current.templateID == t.id
                                                ? "checkmark.circle" : "chevron.right")
                                    }.padding(10)
                                }.background(JournalStyle.card).clipShape(RoundedRectangle(cornerRadius: 16))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 16).stroke(
                                            lineWidth: library.current.templateID == t.id ? 2 : 0))
                            }.buttonStyle(.plain)
                        }
                    }
                }.padding(2)
            }
        }.padding(.horizontal, 14).background(JournalStyle.paper).navigationTitle("水印模板")
            .navigationBarTitleDisplayMode(.inline)
            .sheet(item: $chosen) { p in
                VStack(spacing: 14) {
                    Text("确认水印样式").font(.headline)
                    Sample(preset: p, example: true).clipShape(RoundedRectangle(cornerRadius: 18))
                    Text(WatermarkEditor.shared.label(index: p.template.descriptionRes)).font(.subheadline)
                    Button("确认使用") {
                        if !library.presets.contains(where: { $0.id == p.id }) { library.presets.append(p) }
                        library.selected = p.id
                        chosen = nil
                        dismiss()
                    }.buttonStyle(JournalPrimary())
                }.padding(20).presentationDetents([.medium, .large])
            }
    }
}
struct JournalPrimary: ButtonStyle {
    @AppStorage("theme.accent") var color = 0
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.subheadline.bold()).frame(maxWidth: .infinity, minHeight: 48)
            .foregroundStyle(.black).background(JournalStyle.accent(color), in: Capsule()).opacity(
                configuration.isPressed ? 0.65 : 1)
    }
}

struct CompositionGrid: View {
    var body: some View {
        Canvas { ctx, size in
            for i in 1...2 {
                let x = size.width * CGFloat(i) / 3
                let y = size.height * CGFloat(i) / 3
                var p = Path()
                p.move(to: CGPoint(x: x, y: 0))
                p.addLine(to: CGPoint(x: x, y: size.height))
                p.move(to: CGPoint(x: 0, y: y))
                p.addLine(to: CGPoint(x: size.width, y: y))
                ctx.stroke(p, with: .color(.white.opacity(0.5)), lineWidth: 0.7)
            }
        }.allowsHitTesting(false)
    }
}
