import SwiftUI
import VisionKit

struct BindingScanner: UIViewControllerRepresentable {
    var report: (String) -> Void = { _ in }
    let accept: (String) -> Void
    class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var accept: ((String) -> Void)?
        var report: ((String) -> Void)?
        func receive(_ text: String) {
            guard let callback = accept else { return }
            do {
                _ = try EnterpriseProtocol.binding(text)
                accept = nil
                callback(text)
            } catch {
                report?(error.localizedDescription)
            }
        }
        func dataScanner(
            _ scanner: DataScannerViewController, didAdd items: [RecognizedItem],
            allItems: [RecognizedItem]
        ) {
            inspect(items, scanner)
        }
        func dataScanner(
            _ scanner: DataScannerViewController, didUpdate items: [RecognizedItem],
            allItems: [RecognizedItem]
        ) {
            inspect(items, scanner)
        }
        private func inspect(_ items: [RecognizedItem], _ scanner: DataScannerViewController) {
            guard accept != nil else { return }
            for case .barcode(let code) in items {
                receive(code.payloadStringValue ?? "")
                if accept == nil {
                    scanner.stopScanning()
                    return
                }
            }
        }
        func dataScanner(
            _ scanner: DataScannerViewController,
            becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable
        ) {
            report?("扫码暂不可用，请检查相机权限后重试")
        }
    }
    func makeCoordinator() -> Coordinator {
        let c = Coordinator()
        c.accept = accept
        c.report = report
        return c
    }
    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])], qualityLevel: .accurate, recognizesMultipleItems: true,
            isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        do { try scanner.startScanning() } catch { DispatchQueue.main.async { report("相机启动失败，请重试") } }
        return scanner
    }
    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {}
    static func dismantleUIViewController(_ controller: DataScannerViewController, coordinator: Coordinator) {
        coordinator.accept = nil
        coordinator.report = nil
        controller.stopScanning()
    }
}

struct EnterpriseView: View {
    @ObservedObject var store: EnterpriseStore
    @ObservedObject var location: CaptureLocation
    @Environment(\.dismiss) private var dismiss
    @State private var server = ""
    @State private var username = ""
    @State private var password = ""
    @State private var ticket: String?
    @State private var confirmHTTP = false
    @State private var scan = false
    @State private var scanHint = ""
    @State private var scanID = UUID()
    @State private var confirm = false
    @State private var release = false
    @State private var expanded = false
    var focusSection: String? = nil
    @State private var picker = false
    @State private var draft = [String: String]()
    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                Form {
                    if !location.authorized {
                        Section("企业拍摄需要定位权限") {
                            if location.denied {
                                Link("前往系统设置", destination: URL(string: UIApplication.openSettingsURLString)!)
                            } else {
                                Button("允许使用期间定位") { location.setEnabled(true) }
                            }
                        }
                    }
                    if store.bound {
                        account
                        if !store.blocked { selection.id("watermark") }
                        uploads.id("sync")
                    }
                    if !store.bound || store.blocked { login }
                    if store.bound {
                        Section {
                            Button("解绑企业账号", role: .destructive) { confirm = true }
                        }
                    }
                }
                .scrollContentBackground(.hidden).background(JournalStyle.paper)
                .onAppear {
                    if let focusSection {
                        DispatchQueue.main.async { proxy.scrollTo(focusSection, anchor: .top) }
                    }
                }
            }
            .disabled(store.busy)
            .navigationTitle("企业服务").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("返回", systemImage: "arrow.left") { dismiss() }.disabled(store.busy)
                }
            }
            .confirmationDialog("释放已同步的私有副本？", isPresented: $release, titleVisibility: .visible) {
                Button("核验并释放", role: .destructive) {
                    Task { await store.perform { try await store.releaseCopies() } }
                }
            } message: {
                Text("只释放与相册原片及服务端回执摘要一致的私有文件，保留相册照片和同步记录。")
            }
            .interactiveDismissDisabled(store.busy)
            .alert(
                "企业服务",
                isPresented: Binding(get: { !store.message.isEmpty }, set: { if !$0 { store.message = "" } })
            ) {
                Button("知道了") { store.message = "" }
            } message: {
                Text(store.message)
            }
            .confirmationDialog("解绑企业账号", isPresented: $confirm, titleVisibility: .visible) {
                if store.pending.isEmpty {
                    Button("确认解绑", role: .destructive) {
                        Task { await store.perform { try await store.unbind() } }
                    }
                }
                Button("取消", role: .cancel) {}
            } message: {
                if let first = store.pending.first, let last = store.pending.last {
                    Text(
                        "从 \(first.capturedAt) 到 \(last.capturedAt) 还有 \(store.pending.count) 张照片尚未同步，请完成补传后再解绑。"
                    )
                } else {
                    Text("解绑后停止企业拍摄和同步，保留本地照片。")
                }
            }
            .sheet(isPresented: $scan) {
                NavigationStack {
                    BindingScanner(report: { scanHint = $0 }) { raw in
                        scan = false
                        guard let (address, code) = try? EnterpriseProtocol.binding(raw) else {
                            store.message = "无法读取二维码，请使用账号登录"
                            return
                        }
                        server = address
                        ticket = code
                    }
                    .id(scanID)
                    .safeAreaInset(edge: .bottom) {
                        HStack {
                            Text(scanHint.isEmpty ? "请对准企业控制台生成的绑定二维码" : scanHint)
                                .font(.callout)
                            Spacer()
                            Button("重试") {
                                scanHint = ""
                                scanID = UUID()
                            }.buttonStyle(.bordered)
                        }.padding().background(.regularMaterial)
                    }
                    .navigationTitle("扫描企业绑定码").navigationBarTitleDisplayMode(.inline).toolbar {
                        Button("取消") { scan = false }
                    }
                }
            }
        }.tint(.primary)
    }
    private var address: String {
        (store.bound ? store.server : server).trimmingCharacters(in: .whitespacesAndNewlines)
    }
    private var insecure: Bool { address.lowercased().hasPrefix("http:") }
    private var warning: some View {
        Label("连接不安全 · HTTP 明文传输", systemImage: "exclamationmark.triangle")
            .font(.footnote).foregroundStyle(.orange)
    }
    private func connect(_ address: String) {
        Task {
            await store.perform {
                try await store.activate(
                    address,
                    username: store.bound ? store.state.text("username") : username,
                    password: password, ticket: ticket, authorized: location.authorized)
                password = ""
                ticket = nil
            }
        }
    }

    private var login: some View {
        Section(store.bound ? "恢复原账号" : "绑定企业") {
            if !store.bound {
                if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    Button("扫描绑定码", systemImage: "qrcode.viewfinder") { scanHint = ""; scan = true }
                }
                TextField("https://企业服务域名", text: $server).keyboardType(.URL).disabled(ticket != nil)
                if ticket == nil {
                    TextField("账号", text: $username).textContentType(.username)
                } else {
                    Button("改用账号密码") { ticket = nil }
                }
            }
            if ticket == nil {
                SecureField("密码", text: $password)
            } else {
                Text("请确认以上地址属于你的企业，确认后将提交一次性绑定码。").font(.footnote)
            }
            if insecure && !store.bound { warning }
            Button(store.busy ? "连接中…" : ticket == nil ? "登录并绑定" : "确认绑定至以上服务器") {
                do {
                    let target = try EnterpriseProtocol.endpoint(address)
                    if insecure { confirmHTTP = true } else { connect(target) }
                } catch {
                    store.message = error.localizedDescription
                }
            }.buttonStyle(JournalPrimary()).disabled(
                !location.authorized || (ticket == nil && password.isEmpty))
        }.textInputAutocapitalization(.never).autocorrectionDisabled()
            .alert("连接不安全", isPresented: $confirmHTTP) {
                Button("取消", role: .cancel) {}
                Button("仍然连接", role: .destructive) { connect(address) }
            } message: {
                Text("\(address)\nHTTP 不加密。绑定码、密码、照片和位置可能被截获或篡改。仅在可信局域网内继续。")
            }
    }
    private var account: some View {
        let user = store.config.object("user")
        return Section(store.config.object("organization").text("name")) {
            if insecure { warning }
            JournalRow("building.2", user.text("name"), store.config.object("organization").text("name"))
            LabeledContent(
                "部门",
                value: store.config.object("department").text("name").isEmpty
                    ? "未分配部门" : store.config.object("department").text("name"))
            LabeledContent(
                "角色",
                value: ["member": "成员", "admin": "企业管理员", "owner": "企业所有者", "auditor": "审计员"][
                    user.text("role")]
                    ?? user.text("role"))
            LabeledContent("账号有效期", value: String(user.text("expiresAt").prefix(10)))
            Toggle(
                "企业模式",
                isOn: Binding(
                    get: { store.enabled },
                    set: { v in
                        do {
                            try store.setEnabled(v, authorized: location.authorized)
                            if v { Task { await store.sync() } }
                        } catch { store.message = error.localizedDescription }
                    }))
            if let action = store.versionAction {
                Text("需要" + action + "客户端后才能拍摄").foregroundStyle(.orange)
                if let url = URL(string: store.versions.text(action == "升级" ? "upgradeUrl" : "downgradeUrl")),
                    url.scheme == "https", url.host != nil, url.user == nil
                {
                    Link("前往" + action, destination: url)
                }
            }
            Text(store.busy ? "正在同步…" : store.blocked ? "授权待恢复，请联网同步" : store.notice).font(.footnote)
                .lineLimit(2, reservesSpace: true)
        }
    }
    private var selection: some View {
        Section("项目与水印") {
            Picker("项目", selection: Binding(get: { store.projectID }, set: { id in choose(project: id) })) {
                ForEach(store.projects.indices, id: \.self) { i in
                    Text(store.projects[i].text("name")).tag(store.projects[i].text("id"))
                }
            }.disabled(store.policy.text("projectMode") == "forced")
            Button {
                picker = true
            } label: {
                JournalRow("square.3.layers.3d", store.template.text("name"), "选择企业水印")
            }.disabled(store.templates.isEmpty || store.blocked).sheet(isPresented: $picker) {
                EnterprisePicker(store: store) { choose(template: $0) }
            }
            if store.templates.isEmpty { Text("当前项目没有可用水印") }
            ForEach(store.editable.indices, id: \.self) { i in
                let f = store.editable[i]
                let key = f.text("id")
                LabeledContent(f.text("label") + (f["required"] as? Bool == true ? " *" : "")) {
                    TextField(
                        "填写内容",
                        text: Binding(
                            get: { draft[key] ?? store.fields[key] as? String ?? f.text("value") },
                            set: { draft[key] = String($0.prefix(500)) })
                    ).multilineTextAlignment(.trailing)
                }
            }
            if !draft.isEmpty {
                Button("保存字段并更新授权") {
                    let values = store.fields.merging(draft) { $1 }
                    guard
                        !store.editable.contains(where: {
                            $0["required"] as? Bool == true
                                && (values[$0.text("id")] as? String ?? $0.text("value")).trimmingCharacters(
                                    in: .whitespacesAndNewlines
                                ).isEmpty
                        })
                    else {
                        store.message = "必填项不能为空"
                        return
                    }
                    choose(values: values)
                }.buttonStyle(JournalPrimary())
            }
        }
    }
    private func choose(project: String? = nil, template: String? = nil, values: Object? = nil) {
        do {
            try store.select(project: project, template: template, values: values)
            draft = [:]
            Task { await store.sync() }
        } catch { store.message = error.localizedDescription }
    }
    private var uploads: some View {
        Section("照片同步") {
            LabeledContent("离线可拍", value: "\(store.remaining) 张")
            LabeledContent(
                "已拍摄 / 已上传 / 待处理",
                value:
                    "\(store.records.count) / \(store.records.count-store.pending.count) / \(store.pending.count)"
            )
            LabeledContent("补传宽限期", value: "\(Int(store.policy.number("uploadGraceDays"))) 天")
            if let time = try? EnterpriseProtocol.date(store.state.text("time")) {
                LabeledContent("上次校时", value: time.formatted(date: .abbreviated, time: .shortened))
            }
            DisclosureGroup("最近同步记录", isExpanded: $expanded) {
                ForEach(Array(store.records.reversed().prefix(30))) { item in
                    VStack(alignment: .leading) {
                        Text(item.id).font(.caption).textSelection(.enabled)
                        Text(
                            ["synced": "已上传", "blocked": "被拒绝", "failed": "上传失败", "review": "等待补传审批"][
                                item.status] ?? "待上传"
                        ).font(.footnote)
                    }
                }
            }
            ForEach(store.pending) { item in
                VStack(alignment: .leading) {
                    if let date = try? EnterpriseProtocol.date(item.capturedAt) {
                        Text(date.formatted(date: .abbreviated, time: .standard)).font(.caption)
                    }
                    if let deadline = try? EnterpriseProtocol.date(item.deadline) {
                        Text("自动补传截止 " + deadline.formatted(date: .abbreviated, time: .shortened)).font(
                            .caption
                        ).foregroundStyle(.secondary)
                    }
                    Text(
                        ["review": "待审批", "blocked": "补传被拒，已保留原片", "failed": item.issue][item.status] ?? "待上传"
                    ).font(.footnote)
                }
            }
            LabeledContent(
                "同步异常",
                value: String(store.pending.filter { ["blocked", "failed"].contains($0.status) }.count) + " 张"
            )
            Text(
                "离线授权最长 \(Int(store.policy.number("leaseHours"))) 小时 · 每批 \(Int(store.policy.number("reserveCount"))) 个编号"
            ).font(.footnote)
            Button("释放已同步副本") { release = true }.disabled(
                store.blocked || !store.records.contains { $0.hasReceipt })
            Button("立即同步", systemImage: "arrow.triangle.2.circlepath") { Task { await store.sync() } }
        }
    }
}

struct EnterprisePreview: View {
    var wide: Bool = false
    var landscape = false
    @ObservedObject var store: EnterpriseStore
    @ObservedObject var location: CaptureLocation
    @State private var overlay: UIImage?
    @State private var issue = ""
    var body: some View {
        ZStack {
            if let overlay { Image(uiImage: overlay).resizable().scaledToFit() }
            if !issue.isEmpty {
                Text(issue).font(.caption).padding(10).foregroundStyle(.white).background(
                    .black.opacity(0.7), in: Capsule())
            }
        }.task(
            id: String(landscape) + String(wide) + store.templateID + store.projectID
                + String(store.state.number("version"))
                + String(describing: store.fields) + String(store.blocked)
        ) {
            overlay = nil
            while !Task.isCancelled {
                do {
                    try requireClient(
                        !store.blocked && !store.template.isEmpty && store.versionAction == nil,
                        "请检查企业服务授权和水印")
                    let doc = store.document
                    let date = try LeaseClock.now(store.state)
                    var context: Object = [
                        "timestamp": Int64(date.timeIntervalSince1970 * 1000),
                        "timeZone": TimeZone.current.identifier,
                        "projectName": store.projects.first { $0.text("id") == store.projectID }?.text("name")
                            ?? "", "photographer": store.config.object("user").text("name"),
                        "fields": store.fields, "code": "拍摄时自动分配", "locationDisplay": "COORDINATES",
                    ]
                    if let fix = location.fix, !location.text.isEmpty {
                        context["latitude"] = fix.coordinate.latitude
                        context["longitude"] = fix.coordinate.longitude
                    }
                    let size = PhotoStamp.previewSize(wide: wide, landscape: landscape)
                    let image = try await Task.detached(priority: .userInitiated) {
                        try EnterpriseRenderer.shared.overlay(
                            document: doc, context: context,
                            size: size)
                    }.value
                    if Task.isCancelled { return }
                    overlay = image
                    issue = ""
                } catch {
                    overlay = nil
                    issue = error.localizedDescription
                }
                try? await Task.sleep(for: .seconds(1))
            }
        }.allowsHitTesting(false)
    }
}
