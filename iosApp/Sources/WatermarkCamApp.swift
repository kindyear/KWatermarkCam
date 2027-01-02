import AVFoundation
import BackgroundTasks
import Network
import SwiftUI
import WatermarkShared

@main
struct WatermarkCamApp: App {
    init() {
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil {
            BackgroundSync.register()
        }
    }
    var body: some Scene {
        WindowGroup {
            #if DEBUG
                if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {
                    Color.clear.onAppear { UIApplication.shared.isIdleTimerDisabled = true }
                } else {
                    CameraScreen(enterprise: BackgroundSync.store)
                }
            #else
                CameraScreen(enterprise: BackgroundSync.store)
            #endif
        }
    }
}

struct FieldEditor: UIViewControllerRepresentable {
    let name: String
    let value: String
    let save: (String, String) -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        WatermarkEditor.shared.controller(initialName: name, initialValue: value) { name, value in
            save(name, value)
        }
    }
    func updateUIViewController(_ view: UIViewController, context: Context) {}
}

struct CameraScreen: View {
    @Environment(\.scenePhase) private var phase
    @StateObject private var camera = Camera()
    @State private var library: PersonalLibrary
    private let preferences: UserDefaults
    init(enterprise: EnterpriseStore, preferences: UserDefaults = .standard) {
        self.enterprise = enterprise
        self.preferences = preferences
        _library = State(initialValue: PersonalLibrary.load(preferences))
    }
    @StateObject private var location = CaptureLocation()
    @ObservedObject var enterprise: EnterpriseStore
    @State private var focusSection: String?
    @State private var service = false
    @State private var saved = false
    private static let formatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return formatter
    }()

    private func stamp(_ date: Date) -> Stamp {
        if !mark {
            return Stamp(text: "", layout: library.current.template.layout, title: library.current.title)
        }
        return library.current.stamp(time: Self.formatter.string(from: date), location: location.display)
    }

    private func shutter() {
        camera.flashMode = flash
        camera.wide = wide
        guard enterprise.enabled else {
            let date = Date()
            camera.takePhoto(stamp: stamp(date), date: date)
            return
        }
        Task {
            do {
                try requireClient(location.authorized, "企业拍摄需要定位权限")
                let shot = try await enterprise.prepare(location: location.fix, precise: location.precise)
                guard phase == .active && location.authorized && !service else { return }
                let receipt = Stamp(
                    text: shot.context.text("projectName") + " · " + shot.ticket.text("id"),
                    layout: library.current.template.layout, title: enterprise.template.text("name"))
                camera.takePhoto(stamp: receipt, date: shot.date, corporate: shot)
            } catch { camera.message = error.localizedDescription }
        }
    }
    @AppStorage("camera.grid") var grid = false
    @AppStorage("camera.wide") var wide = false
    @AppStorage("camera.flash") var flash = 0
    @AppStorage("camera.front") var front = false
    @AppStorage("camera.mark") var mark = true
    @AppStorage("theme.accent") var color = 0
    @AppStorage("theme.mode") var theme = 0
    @State private var path = [Page]()
    @State private var lensSheet = false
    @State private var blink = false
    @State private var discard = false
    @State private var versionPrompt = false
    @State private var thumb: UIImage?
    private var accent: Color { JournalStyle.accent(color) }
    private var locked: Bool { camera.busy || (enterprise.enabled && enterprise.busy) }
    private var store: PhotoJournal { .forOwner(enterprise.enabled ? enterprise.owner : nil) }
    private var toolbar: some View {
        HStack {
            Button {
                flash = (flash + 1) % 3
            } label: {
                Image(systemName: ["bolt.slash", "bolt.fill", "bolt.badge.automatic"][flash]).frame(
                    width: 44, height: 44)
            }.disabled(!camera.hasFlash).accessibilityLabel("闪光灯")
            Spacer()
            Button(wide ? "16:9" : "4:3") { wide.toggle() }.font(.subheadline.bold()).frame(
                minWidth: 44, minHeight: 44)
            Spacer()
            if enterprise.enabled {
                Button {
                    service = true
                } label: {
                    Label("企业模式", systemImage: "building.2").font(.caption.bold()).padding(9).background(
                        accent, in: Capsule()
                    ).foregroundStyle(.black)
                }
                Spacer()
            }
            Button {
                grid.toggle()
            } label: {
                Image(systemName: "square.grid.3x3").frame(width: 44, height: 44).background(
                    grid ? accent : Color.clear, in: Circle()
                ).foregroundStyle(grid ? Color.black : Color.primary)
            }.accessibilityLabel("构图网格")
            Spacer()
            Button {
                path.append(.settings)
            } label: {
                Image(systemName: "gearshape").frame(width: 44, height: 44)
            }.accessibilityLabel("设置")
        }.font(.system(size: 19)).padding(.horizontal, 8).disabled(locked)
    }
    private func preview(landscape: Bool) -> some View {
        let size = PhotoStamp.previewSize(wide: wide, landscape: landscape)
        return Color.black.aspectRatio(size.width / size.height, contentMode: .fit)
            .overlay { Viewfinder(camera: camera) }
            .overlay {
                if grid {
                    CompositionGrid()
                }
                if enterprise.enabled {
                    if !service && phase == .active && path.isEmpty {
                        EnterprisePreview(
                            wide: wide, landscape: landscape, store: enterprise, location: location)
                    }
                } else if mark {
                    TimelineView(.periodic(from: .now, by: 1)) { time in
                        Image(uiImage: PhotoStamp.preview(stamp(time.date), wide: wide, landscape: landscape))
                            .resizable()
                            .scaledToFit()
                    }.allowsHitTesting(false)
                }
                if access != .authorized {
                    VStack(spacing: 16) {
                        Text("需要使用相机").font(.headline)
                        if access == .notDetermined {
                            Button("授予拍摄权限") { handled = false }
                        } else {
                            Link("前往系统设置", destination: URL(string: UIApplication.openSettingsURLString)!)
                        }
                    }.foregroundStyle(.white)
                }
            }.clipped()
            .overlay(alignment: .top) {
                VStack {
                    HStack(spacing: 4) {
                        ForEach([CGFloat(1), 2, 3, 5].filter { $0 <= camera.maxZoom }, id: \.self) { z in
                            let selected = abs(camera.zoom - z) < 0.05
                            Button {
                                camera.setZoom(z)
                            } label: {
                                Text("\(Int(z))×").font(.caption.bold()).frame(width: 36, height: 36)
                                    .foregroundStyle(selected ? .black : .white).background(
                                        selected ? accent : Color.clear, in: Circle())
                            }
                        }
                        if abs(camera.zoom.rounded() - camera.zoom) > 0.05 || camera.zoom.rounded() == 4 {
                            Text(String(format: "%.1f×", camera.zoom)).font(.caption).foregroundStyle(.white)
                                .padding(.horizontal, 6)
                        }
                    }.padding(3).background(.black.opacity(0.56), in: Capsule())
                    if saved {
                        Text("照片已写入相册").font(.caption).foregroundStyle(.white).padding(9).background(
                            .black.opacity(0.65), in: Capsule())
                    }
                }.padding(10)
            }
            .overlay(alignment: .bottomTrailing) {
                if !enterprise.enabled {
                    Button {
                        path.append(.location)
                    } label: {
                        Image(systemName: "location.viewfinder").frame(width: 44, height: 44).background(
                            .black.opacity(0.52), in: Circle()
                        ).foregroundStyle(.white)
                    }.padding(8).accessibilityLabel("水印与位置")
                }
            }.overlay { Color.white.opacity(blink ? 0.65 : 0).allowsHitTesting(false) }
            .onChange(of: camera.exposure) { _, _ in
                blink = true
                withAnimation(.easeOut(duration: 0.155)) { blink = false }
            }
            .task(id: camera.savedCount) {
                guard camera.savedCount > 0 else { return }
                saved = true
                try? await Task.sleep(for: .seconds(1.5))
                saved = false
            }
    }
    private func tool(_ name: String, _ icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(name, systemImage: icon).font(.system(size: 14, weight: .medium)).lineLimit(1)
                .minimumScaleFactor(0.7).frame(maxWidth: .infinity, minHeight: 48).contentShape(Rectangle())
        }
    }
    private var syncLabel: String {
        let errors = enterprise.pending.filter { ["failed", "blocked"].contains($0.status) }.count
        if errors > 0 { return "异常 " + String(errors) }
        return enterprise.pending.isEmpty
            ? "已传 " + String(enterprise.records.count) : "待传 " + String(enterprise.pending.count)
    }
    private var tools: some View {
        HStack(spacing: 0) {
            if enterprise.enabled {
                Button {
                    service = true
                } label: {
                    VStack(alignment: .leading) {
                        Text(
                            enterprise.projects.first { $0.text("id") == enterprise.projectID }?.text("name")
                                ?? "拍摄项目"
                        ).font(.subheadline.bold())
                        Text(enterprise.template.text("name")).font(.caption).foregroundStyle(.secondary)
                    }.lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                }
                Button {
                    focusSection = "sync"
                    service = true
                } label: {
                    VStack {
                        Image(systemName: "icloud")
                        Text(syncLabel).font(.caption)
                    }
                }.padding(.horizontal, 10)
                Divider().frame(height: 22)
                tool("水印", "square.3.layers.3d") {
                    focusSection = "watermark"
                    service = true
                }.frame(width: 80)
            } else {
                tool("模板", "square.3.layers.3d") { path.append(.templates) }
                Divider().frame(height: 22)
                tool("编辑水印", "pencil") { path.append(.editor) }
                Divider().frame(height: 22)
                tool("预设", "folder") { path.append(.presets) }
            }
        }.padding(.horizontal, 10).frame(height: 60).background(
            accent.opacity(0.08), in: RoundedRectangle(cornerRadius: 20)
        ).background(JournalStyle.card, in: RoundedRectangle(cornerRadius: 20)).padding(.horizontal, 16)
            .disabled(locked)
    }
    private var controls: some View {
        HStack {
            Button {
                path.append(.gallery)
            } label: {
                Group {
                    if let thumb {
                        Image(uiImage: thumb).resizable().scaledToFill()
                    } else {
                        Image(systemName: "photo.stack")
                    }
                }.frame(width: 50, height: 50).background(JournalStyle.card).clipShape(
                    RoundedRectangle(cornerRadius: 15))
            }.accessibilityLabel("照片记录").disabled(enterprise.enabled && enterprise.blocked)
            Spacer()
            if camera.busy {
                ProgressView("正在保存").frame(height: 76)
            } else if let image = camera.retryImage {
                VStack {
                    Button("重试保存") { camera.save(image) }.buttonStyle(.bordered)
                    Button("放弃这次保存", role: .destructive) { discard = true }.font(.caption)
                }.alert("放弃这次保存？", isPresented: $discard) {
                    Button("取消", role: .cancel) {}
                    Button("放弃保存", role: .destructive) { camera.discardRetry() }
                } message: {
                    Text("未写入相册的个人照片将丢失，企业上传队列和已保存照片不受影响。")
                }
            } else {
                Button {
                    shutter()
                } label: {
                    Circle().fill(accent).frame(width: 66, height: 66).padding(5).overlay(
                        Circle().stroke(accent, lineWidth: 2))
                }.disabled(!camera.ready || locked).accessibilityLabel("拍照")
            }
            Spacer()
            Image(systemName: "camera.rotate").font(.title2).frame(width: 50, height: 50).background(
                JournalStyle.card, in: Circle()
            ).contentShape(Circle())
                .gesture(
                    LongPressGesture().onEnded { _ in lensSheet = true }.exclusively(
                        before: TapGesture().onEnded { camera.flip() })
                ).accessibilityAddTraits(.isButton).accessibilityLabel("切换镜头").accessibilityAction {
                    camera.flip()
                }.disabled(locked)
        }.padding(.horizontal, 28).padding(.bottom, 6)
    }
    private var home: some View {
        GeometryReader { proxy in
            let landscape = proxy.size.width > proxy.size.height
            VStack(spacing: landscape ? 4 : 10) {
                toolbar
                let layout =
                    landscape ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 10))
                layout {
                    preview(landscape: landscape).frame(maxWidth: .infinity, maxHeight: .infinity)
                    VStack(spacing: landscape ? 24 : 10) {
                        tools
                        controls
                    }.frame(width: landscape ? min(320, max(260, proxy.size.width * 0.38)) : nil)
                }
            }
        }.background(JournalStyle.paper.ignoresSafeArea()).toolbar(.hidden, for: .navigationBar)
            .confirmationDialog("辅助镜头", isPresented: $lensSheet) {
                ForEach(camera.lenses, id: \.uniqueID) { lens in
                    Button(lens.localizedName) { camera.flip(to: lens) }
                }
            }
            .task(id: "\(camera.savedCount)-\(store.directory)-\(enterprise.blocked)-\(path.count)") {
                thumb = nil
                guard path.isEmpty, !enterprise.enabled || !enterprise.blocked else { return }
                let journal = store
                let data = await Task.detached { () -> Data? in
                    guard let files = try? journal.files() else { return nil }
                    for file in files {
                        if let entry = try? journal.visibleEntry(file) { return entry.thumbnail }
                    }
                    return nil
                }.value
                if !Task.isCancelled, let data { thumb = UIImage(data: data) }
            }
    }
    @AppStorage("permissions.intro") var handled = false
    @State private var allowLocation = false
    @State private var access = AVCaptureDevice.authorizationStatus(for: .video)
    private var intro: Bool { !handled && access == .notDetermined }
    private var sessionActive: Bool { phase == .active && !service && path.isEmpty && access == .authorized }
    private var welcome: some View {
        ScrollView {
            VStack(spacing: 22) {
                Image("JournalIcon").resizable().frame(width: 68, height: 68)
                Text("KWatermarkCam").font(.title.bold())
                Text("拍下来，也记下来。").foregroundStyle(.secondary)
                Sample(preset: library.current, example: true).frame(height: 210).clipShape(
                    RoundedRectangle(cornerRadius: 20))
                JournalRow("camera", "允许使用相机 · 必需", "拍摄照片和扫描企业绑定码")
                Toggle(isOn: $allowLocation) { JournalRow("location", "记录拍摄位置 · 可选", "个人模式可手填地点，企业拍摄需要定位") }
                Button("授予拍摄权限") {
                    Task {
                        _ = await AVCaptureDevice.requestAccess(for: .video)
                        access = AVCaptureDevice.authorizationStatus(for: .video)
                        handled = true
                        if allowLocation {
                            library.presets[
                                library.presets.firstIndex(where: { $0.id == library.selected }) ?? 0
                            ].coordinates = true
                        }
                    }
                }.buttonStyle(JournalPrimary())
                Button("暂时不用") { handled = true }
            }.padding(24)
        }.background(JournalStyle.paper)
    }
    private var navigation: some View {
        NavigationStack(path: $path) {
            Group { if intro { welcome } else { home } }.navigationDestination(for: Page.self) { page in
                switch page {
                case .gallery: JournalView(journal: store, enterprise: enterprise)
                case .templates: TemplateGrid(library: $library)
                case .presets: PresetFolders(library: $library)
                case .editor: PresetSheet(draft: library) { library = $0 }
                default:
                    Preferences(
                        page: page, path: $path, library: $library, enterprise: enterprise,
                        location: location, service: $service,
                        openSection: { section in
                            focusSection = section
                            service = true
                        })
                }
            }
        }.tint(.primary).preferredColorScheme(theme == 0 ? nil : theme == 1 ? .light : .dark)
            .onChange(of: sessionActive, initial: true) { _, active in
                UIApplication.shared.isIdleTimerDisabled = active
                if active {
                    versionPrompt = enterprise.enabled && enterprise.versionAction != nil
                    camera.defaultFront = front
                    camera.start()
                } else {
                    camera.stop()
                }
            }

    }
    private var configured: some View {
        navigation.onChange(of: enterprise.enabled ? enterprise.versionAction : nil, initial: true) {
            _, action in
            versionPrompt = action != nil
        }
        .alert("企业客户端需要" + (enterprise.versionAction ?? "更新"), isPresented: $versionPrompt) {
            if let action = enterprise.versionAction,
                let url = URL(
                    string: enterprise.versions.text(action == "升级" ? "upgradeUrl" : "downgradeUrl")),
                url.scheme == "https", url.host != nil, url.user == nil
            {
                Link("前往" + action, destination: url)
            }
            Button("关闭", role: .cancel) {}
        } message: {
            Text("当前版本不在企业支持范围内，个人模式仍可使用。")
        }
        .onChange(of: enterprise.blocked) { _, blocked in
            if blocked && enterprise.enabled && path.contains(.gallery) { path = [] }
        }
        .onChange(of: front) { _, value in
            camera.defaultFront = value
            camera.applyDefaultLens()
        }
        .onChange(of: library.encoded) { _, data in
            if let data { preferences.set(data, forKey: PersonalLibrary.key) }
        }
        .fullScreenCover(isPresented: $service, onDismiss: { focusSection = nil }) {
            EnterpriseView(store: enterprise, location: location, focusSection: focusSection)
        }
        .onChange(of: phase) { _, next in
            if next == .active {
                enterprise.recoverAfterUnlock()
                access = AVCaptureDevice.authorizationStatus(for: .video)
            }
            if next == .background && enterprise.bound && !enterprise.pending.isEmpty { BackgroundSync.schedule() }
        }
    }
    var body: some View {
        configured.onDisappear { UIApplication.shared.isIdleTimerDisabled = false }.task(
            id: phase == .active && enterprise.bound
        ) {
            guard phase == .active && enterprise.bound else { return }
            let changes = AsyncStream<Bool>(bufferingPolicy: .bufferingNewest(1)) { continuation in
                let monitor = NWPathMonitor()
                monitor.pathUpdateHandler = { (result: NWPath) in
                    _ = continuation.yield(result.status == .satisfied)
                }
                continuation.onTermination = { _ in monitor.cancel() }
                monitor.start(queue: DispatchQueue(label: "cn.kindyear.connectivity"))
            }
            var wasOffline = false
            for await online in changes {
                if online && wasOffline { await enterprise.sync() }
                wasOffline = !online
            }
        }
        .onChange(of: camera.queued) { _, _ in Task { await enterprise.sync() } }
        .task(id: phase == .active && enterprise.bound && !service) {
            guard phase == .active && enterprise.bound && !service else { return }
            await enterprise.sync()
        }
        .task(id: phase == .active && enterprise.bound && !enterprise.pending.isEmpty) {
            while !Task.isCancelled && phase == .active && enterprise.bound && !enterprise.pending.isEmpty {
                do { try await Task.sleep(for: .seconds(90)) } catch { return }
                if !enterprise.pending.isEmpty { await enterprise.sync() }
            }
        }
        .onChange(
            of: phase == .active && (enterprise.enabled || library.current.needsLocation), initial: true
        ) { _, enabled in
            location.setEnabled(enabled)
        }
        .onChange(
            of: !enterprise.enabled && library.current.needsLocation && library.current.nearby == true,
            initial: true
        ) { _, value in location.useAddress(value) }
        .alert(
            camera.message ?? "",
            isPresented: Binding(
                get: { camera.message != nil },
                set: { if !$0 { camera.message = nil } }
            )
        ) { Button("确定") { camera.message = nil } }
    }
}

@MainActor enum BackgroundSync {
    static let store = EnterpriseStore()
    static let taskID = "cn.kindyear.kwatermarkcam.sync"
    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: taskID, using: .main) { task in
            let work = Task { @MainActor in
                if !UIApplication.shared.isProtectedDataAvailable {
                    schedule()
                    task.setTaskCompleted(success: false)
                    return
                }
                store.recoverAfterUnlock()
                if store.bound && !store.pending.isEmpty { await store.sync() }
                if store.bound && !store.pending.isEmpty { schedule() }
                task.setTaskCompleted(success: !Task.isCancelled && store.pending.isEmpty)
            }
            task.expirationHandler = { work.cancel() }
        }
    }
    static func schedule() {
        let request = BGProcessingTaskRequest(identifier: taskID)
        request.requiresNetworkConnectivity = true
        request.requiresExternalPower = false
        do { try BGTaskScheduler.shared.submit(request) } catch { store.notice = "后台任务不可用，返回前台后继续同步" }
    }
}
