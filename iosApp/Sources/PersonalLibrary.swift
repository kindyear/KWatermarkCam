import CoreLocation
import SwiftUI
import WatermarkShared

struct ExtraField: Identifiable, Codable {
    var id = UUID()
    var name: String
    var value: String
    var visible = true
}

struct PersonalPreset: Codable, Identifiable {
    var id = UUID()
    var title: String
    var templateID: String
    var values: [String: String] = [:]
    var hidden: Set<String> = []
    var extras: [ExtraField] = []
    var coordinates = false
    var nearby: Bool?
    var folder: UUID?
    var pinned: Bool?

    var template: WatermarkTemplate {
        WatermarkEditor.shared.templates.first { $0.id == templateID } ?? WatermarkEditor.shared.templates[0]
    }
    var needsLocation: Bool {
        coordinates && !hidden.contains("address")
            && (values["address"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
    func stamp(time: String, location: String) -> Stamp {
        var rows = template.fields.compactMap { field -> String? in
            guard !hidden.contains(field.id) else { return nil }
            var value = (values[field.id] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if field.id == "time" { value = time }
            if field.id == "address", needsLocation { value = location }
            return value.isEmpty ? nil : WatermarkEditor.shared.label(index: field.labelRes) + "  " + value
        }
        rows += extras.filter { $0.visible && !$0.value.isEmpty }.map { $0.name + "  " + $0.value }
        return Stamp(text: rows.joined(separator: "\n"), layout: template.layout, title: title, lines: rows)
    }
}

struct PersonalLibrary: Codable {
    var presets: [PersonalPreset]
    var selected: UUID
    var folders: [PresetDirectory]?
    var current: PersonalPreset { presets.first { $0.id == selected } ?? presets[0] }
    static let key = "personal.library.v1"

    static func load(_ defaults: UserDefaults = .standard) -> Self {
        if let data = defaults.data(forKey: key),
            let saved = try? JSONDecoder().decode(Self.self, from: data), !saved.presets.isEmpty
        {
            return saved
        }
        var items = WatermarkEditor.shared.templates.map {
            PersonalPreset(
                title: $0.id == "construction-default"
                    ? "默认工程" : WatermarkEditor.shared.label(index: $0.nameRes), templateID: $0.id,
                values: Dictionary(uniqueKeysWithValues: $0.fields.map { ($0.id, $0.defaultValue) }))
        }
        let index = items.firstIndex { $0.templateID == "daily-moment" } ?? 0
        if let value = defaults.string(forKey: "personal.value") {
            items[index].extras = [
                ExtraField(name: defaults.string(forKey: "personal.label") ?? "现场记录", value: value)
            ]
        }
        return Self(
            presets: items, selected: items[defaults.string(forKey: "personal.value") == nil ? 0 : index].id)
    }
}

struct PresetSheet: View {
    @State var draft: PersonalLibrary
    let save: (PersonalLibrary) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var editing: ExtraField?
    @AppStorage("camera.mark") var mark = true
    @State private var visible = true
    @State private var resetting = false
    @State private var leaving = false
    @State private var initial: Data?
    private var index: Int { draft.presets.firstIndex { $0.id == draft.selected } ?? 0 }

    var body: some View {
        Form {
            Section {
                Sample(preset: draft.current, visible: visible).frame(height: 205).clipShape(
                    RoundedRectangle(cornerRadius: 18))
            }.listRowInsets(EdgeInsets())
            Toggle("显示水印", isOn: $visible)
            Section {
                TextField("预设名称", text: $draft.presets[index].title)
                Button("复制为新预设", systemImage: "plus.square.on.square") {
                    var copy = draft.current
                    copy.id = UUID()
                    copy.title += " 副本"
                    draft.presets.append(copy)
                    draft.selected = copy.id
                }
            }
            Section("水印字段") {
                ForEach(draft.current.template.fields, id: \.id) { field in
                    HStack {
                        let label = WatermarkEditor.shared.label(index: field.labelRes)
                        Text(label).font(.subheadline).frame(width: 88, alignment: .leading)
                        if field.editable {
                            TextField(
                                field.id == "address" ? "手填或使用定位" : "留空隐藏",
                                text: Binding(
                                    get: { draft.current.values[field.id] ?? "" },
                                    set: {
                                        draft.presets[index].values[field.id] = String($0.prefix(500))
                                    }
                                ), axis: .vertical
                            ).lineLimit(1...4)
                        } else {
                            Text("自动更新").foregroundStyle(.secondary)
                        }
                        Spacer()
                        let hidden = draft.current.hidden.contains(field.id)
                        Toggle(
                            label,
                            isOn: Binding(
                                get: { !hidden },
                                set: { enabled in
                                    if enabled {
                                        draft.presets[index].hidden.remove(field.id)
                                    } else {
                                        draft.presets[index].hidden.insert(field.id)
                                    }
                                })
                        ).labelsHidden()
                    }
                }
                Toggle("地点留空时使用实时定位", isOn: $draft.presets[index].coordinates)
                if draft.current.coordinates {
                    Toggle(
                        "优先显示附近地址",
                        isOn: Binding(
                            get: { draft.current.nearby == true },
                            set: { draft.presets[index].nearby = $0 }))
                    Text("查询地址时会使用系统地图服务，无法获取时显示坐标。").font(.caption)
                }
            }
            Section("自定义字段") {
                ForEach(draft.current.extras) { item in
                    HStack {
                        Button(item.name) { editing = item }.buttonStyle(.plain)
                        Spacer()
                        Text(item.value).lineLimit(1).foregroundStyle(.secondary)
                        Toggle(
                            "显示",
                            isOn: Binding(
                                get: { item.visible },
                                set: { visible in
                                    if let i = draft.current.extras.firstIndex(where: { $0.id == item.id }
                                    ) {
                                        draft.presets[index].extras[i].visible = visible
                                    }
                                }
                            )
                        ).labelsHidden()
                    }
                }
                .onDelete { draft.presets[index].extras.remove(atOffsets: $0) }
                .onMove { draft.presets[index].extras.move(fromOffsets: $0, toOffset: $1) }
                Button("添加字段", systemImage: "plus") { editing = ExtraField(name: "", value: "") }
                    .disabled(draft.current.extras.count >= 12)
            }
        }
        .navigationTitle("编辑水印").navigationBarTitleDisplayMode(.inline)
        .scrollContentBackground(.hidden).background(JournalStyle.paper)
        .onAppear {
            if initial == nil {
                initial = draft.encoded
                visible = mark
            }
        }
        .navigationBarBackButtonHidden()
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button("返回", systemImage: "arrow.left") {
                    if draft.encoded != initial || visible != mark { leaving = true } else { dismiss() }
                }
            }
            ToolbarItem(placement: .topBarTrailing) { Button("重置") { resetting = true } }
        }
        .alert("放弃修改？", isPresented: $leaving) {
            Button("继续编辑", role: .cancel) {}
            Button("放弃", role: .destructive) { dismiss() }
        }
        .alert("恢复默认设置？", isPresented: $resetting) {
            Button("取消", role: .cancel) {}
            Button("恢复默认", role: .destructive) {
                let t = draft.current.template
                draft.presets[index].values = Dictionary(
                    uniqueKeysWithValues: t.fields.map { ($0.id, $0.defaultValue) })
                draft.presets[index].hidden = []
                draft.presets[index].extras = []
                draft.presets[index].coordinates = false
                visible = true
            }
        }
        .safeAreaInset(edge: .bottom) {
            Button("保存并使用") {
                mark = visible
                save(draft)
                dismiss()
            }.buttonStyle(JournalPrimary()).disabled(
                draft.current.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ).padding(.horizontal, 16).padding(.vertical, 8).background(JournalStyle.paper)
        }
        .sheet(item: $editing) { item in
            FieldEditor(name: item.name, value: item.value) { name, value in
                var updated = item
                updated.name = name
                updated.value = value
                if let i = draft.current.extras.firstIndex(where: { $0.id == item.id }) {
                    draft.presets[index].extras[i] = updated
                } else {
                    draft.presets[index].extras.append(updated)
                }
                editing = nil
            }
        }
        .toggleStyle(
            SwitchToggleStyle(
                tint: JournalStyle.accent(UserDefaults.standard.integer(forKey: "theme.accent"))))
    }
}

final class CaptureLocation: NSObject, ObservableObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var enabled = false
    private var nearby = false
    private let geocoder = CLGeocoder()
    private var requested: CLLocation?
    @Published private var address = ""
    var display: String {
        guard !text.isEmpty, nearby, !address.isEmpty, let fix, let requested,
            fix.distance(from: requested) < 80
        else { return text }
        return address
    }
    func useAddress(_ value: Bool) {
        nearby = value
        if !value {
            geocoder.cancelGeocode()
            address = ""
            requested = nil
        } else if let fix {
            resolve(fix)
        }
    }
    private func resolve(_ fix: CLLocation) {
        guard nearby, enabled, !geocoder.isGeocoding, abs(fix.timestamp.timeIntervalSinceNow) < 60 else {
            return
        }
        if let requested,
            fix.distance(from: requested) < 80 && abs(requested.timestamp.timeIntervalSinceNow) < 60
        {
            return
        }
        requested = fix
        address = ""
        geocoder.reverseGeocodeLocation(fix) { [weak self] places, _ in
            guard let self, self.nearby, self.requested === fix, let p = places?.first else { return }
            self.address = [p.locality, p.subLocality, p.name].compactMap { $0 }.joined()
        }
    }
    @Published private(set) var fix: CLLocation?
    var authorized: Bool { [.authorizedAlways, .authorizedWhenInUse].contains(manager.authorizationStatus) }
    var precise: Bool { manager.accuracyAuthorization == .fullAccuracy }
    var denied: Bool { [.denied, .restricted].contains(manager.authorizationStatus) }
    @Published private(set) var status = "定位中"
    var text: String {
        guard let fix, abs(fix.timestamp.timeIntervalSinceNow) < 60 else { return "" }
        return String(
            format: "%.5f, %.5f", locale: Locale(identifier: "en_US_POSIX"),
            fix.coordinate.latitude, fix.coordinate.longitude)
    }
    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
    }
    func setEnabled(_ value: Bool) {
        enabled = value
        if !value {
            manager.stopUpdatingLocation()
            fix = nil
            return
        }
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .authorizedAlways, .authorizedWhenInUse:
            status = "定位中"
            manager.startUpdatingLocation()
        default:
            fix = nil
            status = "定位未授权"
        }
    }
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        objectWillChange.send()
        setEnabled(enabled)
    }
    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard enabled, let last = locations.last, last.horizontalAccuracy >= 0 else { return }
        fix = last
        resolve(last)
    }
    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        fix = nil
        status = "定位暂不可用"
    }
}
