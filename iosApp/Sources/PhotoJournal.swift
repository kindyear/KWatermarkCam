import SwiftUI

struct JournalEntry: Codable, Identifiable, Hashable {
    let id: UUID
    let date: Date
    let preset: String
    let text: String
    var thumbnail: Data
    var sourceFile: URL?
    var asset: String?
    var code: String?
    var allowDelete: Bool?
}

// Each file is an independent, atomic receipt. The original remains in Photos.
struct PhotoJournal {
    let directory: URL
    static let personal = PhotoJournal(
        directory: URL.applicationSupportDirectory.appending(
            path: "PersonalJournal" + EnterpriseProtocol.namespace))

    static func forOwner(_ owner: String?) -> PhotoJournal {
        guard let owner else { return personal }
        return PhotoJournal(
            directory: URL.applicationSupportDirectory.appending(
                path: "EnterpriseJournal" + EnterpriseProtocol.namespace
            ).appending(
                path: Data(owner.utf8).digest))
    }

    func record(
        image: UIImage, stamp: Stamp, date: Date, asset: String? = nil, code: String? = nil,
        allowDelete: Bool = false
    ) throws {
        guard
            let data = image.preparingThumbnail(of: CGSize(width: 360, height: 480))?.jpegData(
                compressionQuality: 0.8)
        else { throw CocoaError(.fileWriteUnknown) }
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let entry = JournalEntry(
            id: UUID(), date: date, preset: stamp.title, text: stamp.text, thumbnail: data, asset: asset,
            code: code, allowDelete: allowDelete)
        let file = directory.appending(path: "\(Int64(date.timeIntervalSince1970 * 1000))-\(entry.id).json")
        try JSONEncoder().encode(entry).write(to: file, options: [.atomic, .completeFileProtection])
    }

    func files() throws -> [URL] {
        do {
            return try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)
                .filter { $0.pathExtension == "json" }.sorted { $0.lastPathComponent > $1.lastPathComponent }
        } catch CocoaError.fileReadNoSuchFile { return [] }
    }
    func read(_ url: URL) throws -> JournalEntry {
        try JSONDecoder().decode(JournalEntry.self, from: Data(contentsOf: url))
    }
    func visibleEntry(_ url: URL) throws -> JournalEntry? {
        let entry = try read(url)
        // Older corporate thumbnails lack an owner. Keep their files, but never assign them to a new login.
        if directory == Self.personal.directory, let code = entry.text.components(separatedBy: " · ").last,
            code.hasPrefix("KWC-"), (try? EnterpriseProtocol.check(code)) != nil
        {
            return nil
        }
        return entry
    }
}

struct JournalView: View {
    let journal: PhotoJournal
    @ObservedObject var enterprise: EnterpriseStore
    @Environment(\.dismiss) var dismiss
    @State private var entries = [JournalEntry]()
    @State private var chosen = Set<UUID>()
    @State private var managing = false
    @State private var date: Date?
    @State private var calendar = false
    @State private var current: UUID?
    @State private var busy = false
    @State private var deleting = false
    @State private var issue = ""
    @State private var share: ShareBatch?
    @AppStorage("theme.accent") var color = 0
    private var shown: [JournalEntry] {
        guard let date else { return entries }
        return entries.filter { Calendar.current.isDate($0.date, inSameDayAs: date) }
    }
    private var selection: [JournalEntry] { shown.filter { chosen.contains($0.id) || $0.id == current } }
    private func load() async {
        busy = true
        defer { busy = false }
        let source = journal
        do {
            let result = try await Task.detached(priority: .utility) { () -> ([JournalEntry], Int) in
                var all = [JournalEntry]()
                var failed = 0
                for file in try source.files() {
                    do {
                        if var e = try source.visibleEntry(file) {
                            e.thumbnail = Data()
                            e.sourceFile = file
                            all.append(e)
                        }
                    } catch { failed += 1 }
                }
                return (all, failed)
            }.value
            entries = result.0
            if result.1 > 0 { issue = "部分记录无法读取" }
        } catch { issue = error.localizedDescription }
    }
    private func toggle(_ id: UUID) { if !chosen.insert(id).inserted { chosen.remove(id) } }
    private func shareSelection() {
        let items = selection
        busy = true
        Task {
            defer { busy = false }
            do {
                let batch = try ShareBatch()
                for item in items {
                    let data = try await Album.data(item)
                    try batch.append(item, data)
                }
                share = batch
            } catch { issue = error.localizedDescription }
        }
    }
    private func remove() {
        let items = selection
        busy = true
        Task {
            defer { busy = false }
            do {
                try await Album.delete(items, journal: journal, store: enterprise)
                current = nil
                chosen = []
                managing = false
            } catch { issue = error.localizedDescription }
            await load()
        }
    }
    private func tile(_ e: JournalEntry, _ height: CGFloat) -> some View {
        GeometryReader { geo in
            JournalThumbnail(entry: e).frame(width: geo.size.width, height: height).clipped()
                .overlay(alignment: .topTrailing) {
                    if managing {
                        Image(systemName: chosen.contains(e.id) ? "checkmark.circle.fill" : "circle")
                            .foregroundStyle(chosen.contains(e.id) ? JournalStyle.accent(color) : .white)
                            .font(.title2).shadow(radius: 2).padding(8)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 14)).contentShape(Rectangle())
                .onTapGesture { if managing { toggle(e.id) } else { current = e.id } }
                .onLongPressGesture {
                    managing = true
                    toggle(e.id)
                }
                .accessibilityLabel(e.preset + " " + e.date.formatted()).accessibilityAddTraits(.isButton)
        }.frame(height: height)
    }
    private var grid: some View {
        let groups = Dictionary(grouping: shown) { Calendar.current.startOfDay(for: $0.date) }
        return ScrollView {
            LazyVStack(spacing: 14) {
                HStack {
                    Text("照片记录").font(.title.bold())
                    Spacer()
                    Text("本机 · \(shown.count) 张").font(.caption)
                }.padding(.vertical, 10)
                if let date {
                    Button {
                        self.date = nil
                        chosen = []
                    } label: {
                        Label(
                            date.formatted(date: .abbreviated, time: .omitted) + " · 显示全部",
                            systemImage: "xmark.circle")
                    }
                }
                if managing
                    && selection.contains(where: { !Album.canDelete($0, journal: journal, store: enterprise) }
                    )
                {
                    Text("所选照片中有受保护或缺少原片的记录，无法批量删除。").font(.footnote).foregroundStyle(.secondary)
                }
                if shown.isEmpty && !busy {
                    ContentUnavailableView("还没有拍摄记录", systemImage: "photo")
                    Button("去拍照") { dismiss() }
                }
                ForEach(groups.keys.sorted(by: >), id: \.self) { day in
                    let items = groups[day] ?? []
                    HStack {
                        Text(
                            Calendar.current.isDateInToday(day)
                                ? "今天"
                                : Calendar.current.isDateInYesterday(day)
                                    ? "昨天" : day.formatted(date: .abbreviated, time: .omitted)
                        ).bold()
                        Spacer()
                        Text("\(items.count) 张").font(.caption)
                    }
                    LazyVGrid(
                        columns: Array(
                            repeating: GridItem(.flexible(), spacing: 5), count: min(3, max(1, items.count))),
                        spacing: 5
                    ) {
                        ForEach(items) { entry in tile(entry, items.count == 1 ? 240 : 130) }
                    }
                }
            }.padding(16)
        }.background(JournalStyle.paper)
            .toolbar {
                ToolbarItem(placement: .principal) { if managing { Text("已选 \(chosen.count) 张").bold() } }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button(managing ? "取消" : "管理") {
                        managing.toggle()
                        chosen = []
                    }
                    if !managing { Button("按日期查看", systemImage: "calendar") { calendar = true } }
                }
            }.navigationBarTitleDisplayMode(.inline)
            .safeAreaInset(edge: .bottom) {
                if managing {
                    HStack {
                        Button("分享", systemImage: "square.and.arrow.up") { shareSelection() }
                        Spacer()
                        Button("删除", systemImage: "trash", role: .destructive) { deleting = true }.disabled(
                            !selection.allSatisfy { Album.canDelete($0, journal: journal, store: enterprise) }
                        )
                    }.disabled(chosen.isEmpty).padding().background(.bar)
                }
            }
            .sheet(isPresented: $calendar) {
                NavigationStack {
                    let days = Dictionary(grouping: entries) { Calendar.current.startOfDay(for: $0.date) }
                    List {
                        Button("显示全部（\(entries.count) 张）") {
                            date = nil
                            calendar = false
                        }
                        ForEach(days.keys.sorted(by: >), id: \.self) { day in
                            Button {
                                date = day
                                calendar = false
                            } label: {
                                HStack {
                                    Label(
                                        day.formatted(date: .abbreviated, time: .omitted),
                                        systemImage: "calendar")
                                    Spacer()
                                    Text("\(days[day]?.count ?? 0) 张").foregroundStyle(.secondary)
                                    if day == date { Image(systemName: "checkmark") }
                                }
                            }
                        }
                    }.navigationTitle("按日期查看").navigationBarTitleDisplayMode(.inline)
                        .toolbar { Button("取消") { calendar = false } }
                }.presentationDetents([.medium, .large])
            }
    }
    var body: some View {
        Group {
            if let id = current, let entry = shown.first(where: { $0.id == id }) {
                Viewer(
                    item: entry, items: shown, current: $current, share: shareSelection,
                    remove: { deleting = true }, reload: { Task { await load() } },
                    deletable: Album.canDelete(entry, journal: journal, store: enterprise)
                ).id(id)
            } else {
                grid
            }
        }.disabled(busy).overlay { if busy { ProgressView() } }
            .task { await load() }
            .alert("删除 \(selection.count) 张照片？", isPresented: $deleting) {
                Button("取消", role: .cancel) {}
                Button("删除", role: .destructive) { remove() }
            } message: {
                Text("将删除系统相册中的本机照片和应用记录，已上传的云端照片不受影响。")
            }
            .alert("照片记录", isPresented: Binding(get: { !issue.isEmpty }, set: { _ in issue = "" })) {
                Button("确定") { issue = "" }
            } message: {
                Text(issue)
            }
            .sheet(item: $share) { batch in SharePanel(urls: batch.files) }
    }
}
final class ShareBatch: Identifiable {
    let directory = URL.temporaryDirectory.appending(path: UUID().uuidString)
    var files = [URL]()
    init() throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }
    func append(_ item: JournalEntry, _ data: Data) throws {
        let url = directory.appending(path: item.id.uuidString + ".jpg")
        try data.write(to: url, options: [.atomic, .completeFileProtection])
        files.append(url)
    }
    deinit { try? FileManager.default.removeItem(at: directory) }
}
struct SharePanel: UIViewControllerRepresentable {
    let urls: [URL]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: urls, applicationActivities: nil)
    }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
struct Viewer: View {
    let item: JournalEntry
    let items: [JournalEntry]
    @Binding var current: UUID?
    let share: () -> Void
    let remove: () -> Void
    let reload: () -> Void
    var deletable = false
    @State private var retry = 0
    @AppStorage("theme.accent") var accent = 0
    private var index: Int { items.firstIndex(where: { $0.id == item.id }) ?? 0 }
    private func page(_ delta: Int) {
        let next = index + delta
        guard items.indices.contains(next) else { return }
        current = items[next].id
    }
    @State private var original: Data?
    @State private var full: UIImage?
    @State private var info = false
    @State private var edit = false
    @State private var issue = ""
    @State private var system = false
    private var thumbnails: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack {
                    ForEach(items) { e in
                        Button {
                            current = e.id
                        } label: {
                            JournalThumbnail(entry: e).frame(width: 44, height: 52).clipShape(
                                RoundedRectangle(cornerRadius: 7)
                            ).overlay(
                                RoundedRectangle(cornerRadius: 7).stroke(
                                    e.id == current ? JournalStyle.accent(accent) : Color.clear,
                                    lineWidth: 2))
                        }.id(e.id)
                    }
                }.padding(5)
            }.frame(height: 66).onChange(of: current, initial: true) { _, id in
                if let id { proxy.scrollTo(id, anchor: .center) }
            }
        }
    }

    private var viewerActions: some View {
        HStack {
            Button("分享", systemImage: "square.and.arrow.up", action: share)
            Spacer()
            if item.code == nil {
                Button(action: { edit = true }) {
                    Label("编辑", systemImage: "slider.horizontal.3")
                }.disabled(full == nil)
                Spacer()
            }
            if deletable {
                Button("删除", systemImage: "trash", action: remove)
                Spacer()
            }
            Button("系统查看", systemImage: "arrow.up.right.square") { system = true }.disabled(full == nil)
        }.labelStyle(VerticalLabel()).padding()
    }

    private var photoInformation: String {
        let position = "第 \(index + 1) / \(items.count) 张"
        var lines: [String] = [position, item.preset, item.text]
        if item.code != nil { lines.append("企业原片不能编辑覆盖") }
        return lines.joined(separator: "\n")
    }

    private func loadOriginal() async {
        full = nil
        original = nil
        issue = ""
        guard item.asset != nil else {
            issue = "历史记录仅有预览，原图请在系统相册查看"
            return
        }
        do {
            let bytes = try await Album.data(item)
            if !Task.isCancelled {
                original = bytes
                full = UIImage(data: bytes)
                if full == nil { issue = "无法解码原片" }
            }
        } catch { if !Task.isCancelled { issue = error.localizedDescription } }
    }

    private var viewerContent: some View {
        VStack {
            HStack {
                Button("返回", systemImage: "arrow.left") { current = nil }.labelStyle(.iconOnly)
                Spacer()
                Text(item.date.formatted()).font(.headline)
                Spacer()
                Button("照片信息", systemImage: "ellipsis") { info = true }.labelStyle(.iconOnly)
            }.padding()
            if let image = full {
                PhotoViewport(image: image, page: page)
            } else {
                JournalThumbnail(entry: item, fit: true).frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle()).gesture(
                        DragGesture(minimumDistance: 32).onEnded { gesture in
                            let d = gesture.translation
                            if abs(d.width) > abs(d.height) { page(d.width < 0 ? 1 : -1) }
                        })
            }
            if !issue.isEmpty {
                HStack {
                    Text(issue).font(.caption)
                    if item.asset != nil { Button("重试") { retry += 1 } }
                }
            }
            thumbnails
            viewerActions
        }.foregroundStyle(.white).background(Color.black.ignoresSafeArea()).toolbar(
            .hidden, for: .navigationBar
        )
    }

    var body: some View {
        viewerContent
        .task(id: retry) { await loadOriginal() }
        .alert("照片信息", isPresented: $info) {
            Button("确定") {}
        } message: {
            Text(verbatim: photoInformation)
        }
        .fullScreenCover(isPresented: $edit) {
            if let full { PhotoEdit(original: full, item: item, done: reload) }
        }
        .sheet(isPresented: $system) { if let original { SystemViewer(data: original) } }
    }
}
struct VerticalLabel: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(spacing: 7) {
            configuration.icon.font(.title3)
            configuration.title.font(.caption)
        }
    }
}
private struct JournalThumbnail: View {
    let entry: JournalEntry
    var fit = false
    @State private var image: UIImage?
    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().aspectRatio(contentMode: fit ? .fit : .fill)
            } else {
                JournalStyle.card
            }
        }.task(id: entry.id) {
            image = nil
            guard let url = entry.sourceFile else {
                image = UIImage(data: entry.thumbnail)
                return
            }
            let data = await Task.detached(priority: .utility) {
                try? JSONDecoder().decode(JournalEntry.self, from: Data(contentsOf: url)).thumbnail
            }.value
            if let data, !Task.isCancelled { image = UIImage(data: data) }
        }
    }
}
