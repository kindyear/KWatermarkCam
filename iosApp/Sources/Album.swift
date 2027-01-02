import CoreImage
import Photos
import QuickLook
import SwiftUI
import WatermarkShared

final class AlbumReference { var id: String? }
enum Album {
    static func authorize() async throws {
        let status = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        try requireClient(status == .authorized || status == .limited, "请允许访问对应照片后重试")
    }
    static func asset(_ item: JournalEntry) throws -> PHAsset {
        guard let id = item.asset,
            let asset = PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject
        else { throw ClientError("原图已移除或不在允许访问的相册范围内") }
        return asset
    }
    static func data(_ item: JournalEntry) async throws -> Data {
        try await authorize()
        let original = try asset(item)
        guard let resource = PHAssetResource.assetResources(for: original).first(where: { $0.type == .photo })
        else {
            throw ClientError("无法读取相册原片")
        }
        // Evidence and sharing need the original file bytes, not a rendered Photos rendition.
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true
        let file = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: file) }
        try await PHAssetResourceManager.default().writeData(for: resource, toFile: file, options: options)
        return try Data(contentsOf: file)
    }
    static func insertJPEG(_ bytes: Data) async throws -> String {
        // Import the exact original file. Data-based imports can rewrite JPEG metadata.
        let url = URL.temporaryDirectory.appending(path: UUID().uuidString + ".jpg")
        try bytes.write(to: url, options: [.atomic, .completeFileProtection])
        defer { try? FileManager.default.removeItem(at: url) }
        let ref = AlbumReference()
        try await PHPhotoLibrary.shared().performChanges {
            let options = PHAssetResourceCreationOptions()
            options.shouldMoveFile = true
            let request = PHAssetCreationRequest.forAsset()
            request.addResource(with: .photo, fileURL: url, options: options)
            ref.id = request.placeholderForCreatedAsset?.localIdentifier
        }
        guard let id = ref.id else { throw ClientError("系统未返回相册记录") }
        return id
    }
    static func saveCopy(_ image: UIImage, source: JournalEntry) throws -> Data {
        try requireClient(source.code == nil, "企业原片不支持编辑")
        guard let bytes = image.jpegData(compressionQuality: 0.96) else { throw ClientError("照片编码失败") }
        return bytes
    }
    @discardableResult static func publish(
        _ image: UIImage, source: JournalEntry, journal: PhotoJournal = .personal
    )
        async throws -> Data
    {
        let bytes = try saveCopy(image, source: source)
        let identifier = try await insertJPEG(bytes)
        let stamp = Stamp(
            text: source.text, layout: WatermarkEditor.shared.templates[0].layout,
            title: source.preset + " · 编辑副本")
        try journal.record(image: image, stamp: stamp, date: Date(), asset: identifier)
        return bytes
    }
    @MainActor static func canDelete(_ item: JournalEntry, journal: PhotoJournal, store: EnterpriseStore)
        -> Bool
    {
        guard item.asset != nil else { return false }
        let policy = LocalPhotoPolicy(
            enterpriseMode: store.enabled,
            authorized: store.bound && !store.blocked && store.versionAction == nil,
            canDeleteOwn: store.policy["canDeleteOwn"] as? Bool == true)
        guard let code = item.code else {
            return journal.directory == PhotoJournal.personal.directory && policy.personalAllowed()
        }
        let receipt = store.records.first { $0.id == code }
        return journal.directory == PhotoJournal.forOwner(store.owner).directory
            && policy.enterpriseAllowed(
                synced: receipt?.hasReceipt == true, permittedAtCapture: item.allowDelete == true,
                sameOwner: receipt?.owner == store.owner)
    }
    @MainActor static func delete(_ items: [JournalEntry], journal: PhotoJournal, store: EnterpriseStore)
        async throws
    {
        try await authorize()
        if items.contains(where: { $0.code != nil }) {
            try await store.refreshDeletionPolicy()
        }
        let assets = try items.map { item in
            try requireClient(canDelete(item, journal: journal, store: store), "照片未同步或受企业策略保护")
            return try asset(item)
        }
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetChangeRequest.deleteAssets(assets as NSArray)
        }
        let ids = Set(items.map(\.id))
        for url in try journal.files()
        where ids.contains(where: { url.lastPathComponent.hasSuffix("-" + $0.uuidString + ".json") }) {
            try FileManager.default.removeItem(at: url)
        }
    }
}
struct Adjustments {
    var rotation = 0
    var mirror = false
    var mono = false
    var ratio = 0
    var brightness = 0.0
    var contrast = 1.0
    private static let context = CIContext()
    func render(_ source: UIImage) -> UIImage? {
        guard var img = CIImage(image: source, options: [.applyOrientationProperty: true]) else { return nil }
        for _ in 0..<(rotation % 4) { img = img.oriented(.right) }
        if mirror { img = img.oriented(.upMirrored) }
        if ratio > 0 {
            let r: [CGFloat] = [0, 1, 0.75, 16 / 9]
            let width = floor(min(img.extent.width, img.extent.height * r[ratio]))
            let height = floor(width / r[ratio])
            img = img.cropped(
                to: CGRect(
                    x: floor(img.extent.midX - width / 2), y: floor(img.extent.midY - height / 2),
                    width: width, height: height))
        }
        img = img.applyingFilter(
            "CIColorControls",
            parameters: [
                kCIInputBrightnessKey: brightness, kCIInputContrastKey: contrast,
                kCIInputSaturationKey: mono ? 0 : 1,
            ])
        guard let cg = Self.context.createCGImage(img, from: img.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}
struct PhotoEdit: View {
    let original: UIImage
    let item: JournalEntry
    let done: () -> Void
    @Environment(\.dismiss) var dismiss
    @State private var edits = Adjustments()
    @Environment(\.verticalSizeClass) private var verticalSize
    @State private var tab = 0
    @State private var saving = false
    @State private var error = ""
    var body: some View {
        VStack(spacing: 10) {
            HStack {
                Button("取消") { dismiss() }
                Spacer()
                Text("编辑照片").font(.headline)
                Spacer()
                Button("保存副本") {
                    saving = true
                    let snapshot = edits
                    Task {
                        defer { saving = false }
                        do {
                            guard
                                let image = await Task.detached(operation: { snapshot.render(original) })
                                    .value
                            else { throw ClientError("渲染失败") }
                            try await Album.publish(image, source: item)
                            dismiss()
                            done()
                        } catch { self.error = error.localizedDescription }
                    }
                }
            }.padding(.horizontal)
            let landscape = verticalSize == .compact
            let layout =
                landscape ? AnyLayout(HStackLayout(spacing: 16)) : AnyLayout(VStackLayout(spacing: 16))
            layout {
                if let image = edits.render(
                    original.preparingThumbnail(of: CGSize(width: 960, height: 1280)) ?? original)
                {
                    Image(uiImage: image).resizable().scaledToFit().overlay {
                        if tab == 0 { CompositionGrid() }
                    }.frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                VStack(spacing: 10) {
                    if !error.isEmpty { Text(error).font(.caption).lineLimit(2) }
                    if tab == 0 {
                        Picker("裁剪", selection: $edits.ratio) {
                            Text("原图").tag(0)
                            Text("1:1").tag(1)
                            Text("3:4").tag(2)
                            Text("16:9").tag(3)
                        }.pickerStyle(.segmented)
                        HStack(spacing: 26) {
                            Button("重置", systemImage: "arrow.counterclockwise") { edits = Adjustments() }
                            Button("旋转", systemImage: "rotate.right") { edits.rotation += 1 }
                            Button("翻转", systemImage: "arrow.left.and.right") { edits.mirror.toggle() }
                        }.labelStyle(VerticalLabel())
                    } else {
                        HStack {
                            Text("亮度")
                            Slider(value: $edits.brightness, in: -0.5...0.5)
                        }
                        HStack {
                            Text("对比度")
                            Slider(value: $edits.contrast, in: 0.5...1.5)
                        }
                        Toggle("黑白", isOn: $edits.mono)
                    }
                    Picker("工具", selection: $tab) {
                        Text("裁剪").tag(0)
                        Text("调整").tag(1)
                    }.pickerStyle(.segmented)
                }.frame(width: landscape ? 290 : nil)
            }
        }.padding().background(Color.black.ignoresSafeArea()).disabled(saving).overlay {
            if saving { ProgressView() }
        }.preferredColorScheme(.dark)
            .tint(.yellow)
    }
}
struct SystemViewer: UIViewControllerRepresentable {
    let data: Data
    class Coordinator: NSObject, QLPreviewControllerDataSource {
        let url = URL.temporaryDirectory.appending(path: UUID().uuidString + ".jpg")
        func numberOfPreviewItems(in controller: QLPreviewController) -> Int { 1 }
        func previewController(_ controller: QLPreviewController, previewItemAt index: Int) -> QLPreviewItem {
            url as NSURL
        }
        deinit { try? FileManager.default.removeItem(at: url) }
    }
    func makeCoordinator() -> Coordinator { Coordinator() }
    func makeUIViewController(context: Context) -> QLPreviewController {
        let view = QLPreviewController()
        try? data.write(to: context.coordinator.url, options: .completeFileProtection)
        view.dataSource = context.coordinator
        return view
    }
    func updateUIViewController(_ controller: QLPreviewController, context: Context) {}
}
