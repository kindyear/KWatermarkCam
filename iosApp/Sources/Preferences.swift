import AVFoundation
import Photos
import SwiftUI
import WatermarkShared

enum Page: Hashable {
    case settings, camera, location, theme, privacy, about, templates, presets, editor, gallery, licenses
}
extension PersonalLibrary {
    var encoded: Data? {
        let e = JSONEncoder()
        e.outputFormatting = .sortedKeys
        return try? e.encode(self)
    }
}
struct Preferences: View {
    let page: Page
    @Binding var path: [Page]
    @Binding var library: PersonalLibrary
    @ObservedObject var enterprise: EnterpriseStore
    @ObservedObject var location: CaptureLocation
    @Binding var service: Bool
    var openSection: (String) -> Void = { _ in }
    @AppStorage("camera.grid") var grid = false
    @AppStorage("camera.wide") var wide = false
    @AppStorage("camera.flash") var flash = 0
    @AppStorage("camera.front") var front = false
    @AppStorage("camera.mark") var mark = true
    @AppStorage("theme.accent") var color = 0
    @AppStorage("theme.mode") var theme = 0
    @State private var exitMode = false
    private var index: Int { library.presets.firstIndex { $0.id == library.selected } ?? 0 }
    private var version: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "开发版"
    }
    private var title: String {
        [
            Page.settings: "设置", .camera: "相机偏好", .location: "水印与位置", .theme: "外观与主题", .privacy: "权限与数据",
            .about: "关于 KWatermarkCam", .licenses: "开源许可",
        ][page] ?? "设置"
    }
    func link(_ page: Page, _ icon: String, _ name: String, _ note: String = "") -> some View {
        NavigationLink(value: page) { JournalRow(icon, name, note) }
    }
    private var main: some View {
        Group {
            Section("拍摄模式") {
                Picker(
                    "拍摄模式",
                    selection: Binding(
                        get: { enterprise.enabled },
                        set: { value in
                            if value && (!enterprise.bound || !location.authorized || enterprise.blocked) {
                                service = true
                                return
                            }
                            if !value {
                                exitMode = true
                                return
                            }
                            do {
                                try enterprise.setEnabled(true, authorized: location.authorized)
                                Task { await enterprise.sync() }
                            } catch {
                                enterprise.message = error.localizedDescription
                                service = true
                            }
                        })
                ) {
                    Text("个人模式").tag(false)
                    Text("企业模式").tag(true)
                }.pickerStyle(.segmented).disabled(enterprise.busy).listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
            }
            if enterprise.enabled {
                Button {
                    service = true
                } label: {
                    let org = enterprise.config.object("organization").text("name")
                    let identity = [
                        enterprise.config.object("department").text("name"),
                        enterprise.config.object("user").text("name"),
                    ].filter { !$0.isEmpty }
                    JournalRow("building.2", org.isEmpty ? "企业服务" : org, identity.joined(separator: " · "))
                }
            }
            Section("拍摄与记录") {
                link(.camera, "camera", "相机偏好", "镜头、画幅、闪光灯与网格")
                if enterprise.enabled {
                    Button {
                        openSection("watermark")
                    } label: {
                        JournalRow("square.3.layers.3d", "企业水印", enterprise.template.text("name"))
                    }.disabled(enterprise.blocked)
                    Button {
                        openSection("sync")
                    } label: {
                        JournalRow(
                            "icloud.and.arrow.up", "照片同步",
                            "已上传 \(enterprise.records.count - enterprise.pending.count) · 待处理 \(enterprise.pending.count)"
                        )
                    }
                    Button {
                        exitMode = true
                    } label: {
                        JournalRow("square.3.layers.3d", "水印与位置", "自定义水印需退出企业模式").opacity(0.5)
                    }
                } else {
                    link(.location, "square.3.layers.3d", "水印与位置", "模板、内容预设与自动定位")
                }
                link(.gallery, "photo", "照片记录", "系统相册与本机记录").disabled(
                    enterprise.enabled && enterprise.blocked)
            }
            if !enterprise.enabled {
                Section("高级功能") {
                    Button {
                        service = true
                    } label: {
                        JournalRow(
                            "building.2", "企业服务",
                            enterprise.bound
                                ? enterprise.config.object("organization").text("name") : "绑定企业账号")
                    }
                }
            }
            Section("应用") {
                link(
                    .theme, "paintpalette", "外观与主题",
                    ["跟随系统", "浅色", "深色"][theme] + " · " + JournalStyle.names[color])
                link(.privacy, "checkmark.shield", "权限与数据", "相机、定位与照片存储")
                link(.about, "info.circle", "关于 KWatermarkCam", "版本 " + version)
            }
        }.alert("退出企业模式？", isPresented: $exitMode) {
            Button("不退出", role: .cancel) {}
            Button("退出", role: .destructive) {
                do { try enterprise.setEnabled(false, authorized: location.authorized) } catch {
                    enterprise.message = error.localizedDescription
                    service = true
                }
            }
        } message: {
            Text("退出后可自定义水印。个人照片不会自动同步至企业，请先与管理员确认风险。已有待传照片继续补传。")
        }
    }
    private var appearance: some View {
        Group {
            Section("显示模式") {
                Picker("显示模式", selection: $theme) {
                    Text("跟随系统").tag(0)
                    Text("浅色").tag(1)
                    Text("深色").tag(2)
                }.pickerStyle(.segmented)
            }
            Section("主题色") {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 3)) {
                    ForEach(0..<6, id: \.self) { i in
                        Button {
                            color = i
                        } label: {
                            VStack {
                                Circle().fill(JournalStyle.colors[i]).frame(width: 40, height: 40).overlay {
                                    if i == color { Image(systemName: "checkmark").foregroundStyle(.black) }
                                }
                                Text(JournalStyle.names[i]).font(.caption)
                            }.frame(maxWidth: .infinity).padding(.vertical, 10).overlay(
                                RoundedRectangle(cornerRadius: 15).stroke(lineWidth: color == i ? 2 : 0))
                        }.buttonStyle(.plain)
                    }
                }
            }
            Section("相机预览") {
                HStack {
                    Text("企业模式").font(.caption).padding(10).background(
                        JournalStyle.accent(color), in: Capsule()
                    ).foregroundStyle(.black)
                    Spacer()
                    Circle().fill(JournalStyle.accent(color)).frame(width: 52, height: 52).padding(4).overlay(
                        Circle().stroke(JournalStyle.accent(color), lineWidth: 2))
                    Spacer()
                    Label("水印", systemImage: "square.3.layers.3d")
                }
            }
            Text("更改自动保存，仅影响界面，不改变照片和企业水印。").font(.footnote)
        }
    }
    var body: some View {
        Form {
            switch page {
            case .settings: main
            case .camera:
                Section("默认镜头") {
                    Picker("镜头", selection: $front) {
                        Text("后置").tag(false)
                        Text("前置").tag(true)
                    }.pickerStyle(.segmented)
                }
                Section("默认画幅") {
                    Picker("画幅", selection: $wide) {
                        Text("4:3").tag(false)
                        Text("16:9").tag(true)
                    }.pickerStyle(.segmented)
                }
                Section("闪光灯") {
                    Picker("闪光灯", selection: $flash) {
                        Text("关闭").tag(0)
                        Text("开启").tag(1)
                        Text("自动").tag(2)
                    }.pickerStyle(.segmented)
                }
                Toggle("构图网格", isOn: $grid)
                JournalRow("camera.aperture", "辅助镜头", "长按相机右下角的翻转按钮，查看可用镜头。")
            case .location:
                Toggle("显示个人水印", isOn: $mark)
                link(
                    .templates, "square.3.layers.3d", "水印模板",
                    WatermarkEditor.shared.label(index: library.current.template.nameRes))
                link(.presets, "folder", "内容预设", library.current.title)
                link(.editor, "pencil", "编辑水印")
                Section("手填地点优先") {
                    Toggle("自动定位", isOn: $library.presets[index].coordinates)
                    Picker(
                        "定位显示",
                        selection: Binding(
                            get: { library.current.nearby ?? false },
                            set: { library.presets[index].nearby = $0 })
                    ) {
                        Text("经纬度").tag(false)
                        Text("附近名称").tag(true)
                    }.pickerStyle(.segmented)
                    Text("附近名称可能使用系统网络服务。无法获取时显示坐标。").font(.footnote)
                }
            case .theme: appearance
            case .privacy:
                JournalRow(
                    "camera", "相机",
                    AVCaptureDevice.authorizationStatus(for: .video) == .authorized ? "已授权" : "未授权")
                JournalRow(
                    "location", "位置", location.authorized ? (location.precise ? "精确位置" : "大致位置") : "未授权")
                let permission = PHPhotoLibrary.authorizationStatus(for: .readWrite)
                JournalRow(
                    "photo.on.rectangle", "系统相册",
                    permission == .authorized
                        ? "已授权"
                        : permission == .limited
                            ? "部分照片"
                            : PHPhotoLibrary.authorizationStatus(for: .addOnly) == .authorized
                                ? "仅添加照片" : "未授权")
                Link("系统权限设置", destination: URL(string: UIApplication.openSettingsURLString)!)
                Section("个人模式") { Text("无需账号。照片保存在系统相册，预设和记录留在本机。") }
                Section("企业模式") { Text("企业拍摄需要位置。照片、位置与拍摄信息会同步至绑定的企业后台。停用模式不会删除待上传的原片。") }
            case .about:
                VStack(spacing: 14) {
                    Image("JournalIcon").resizable().frame(width: 86, height: 86)
                    Text("KWatermarkCam").font(.title2.bold())
                    Text(version)
                    Text("给照片加上时间、地点和你的现场记录。").font(.footnote)
                }.frame(maxWidth: .infinity).padding()
                link(.privacy, "lock", "隐私与数据")
                link(.licenses, "doc.text", "开源许可")
                Link("反馈问题", destination: URL(string: "https://github.com/kindyear/KWatermarkCam/issues")!)
            case .licenses:
                ForEach(["LICENSE", "LICENSE-EXCEPTION", "NOTICE"], id: \.self) { file in
                    if let url = Bundle.main.url(forResource: file, withExtension: nil),
                        let text = try? String(contentsOf: url, encoding: .utf8)
                    {
                        NavigationLink(file) {
                            ScrollView { Text(text).font(.caption).textSelection(.enabled).padding() }
                                .navigationTitle(file)
                        }
                    }
                }
            default: EmptyView()
            }
        }.scrollContentBackground(.hidden).background(JournalStyle.paper).navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline).toggleStyle(
                SwitchToggleStyle(tint: JournalStyle.accent(color)))
    }
}
