import AVFoundation
import CoreLocation
import Photos
import SwiftUI
import Vision
import VisionKit
import WatermarkShared
import XCTest

@testable import KWatermarkCam

final class PersonalTests: XCTestCase {
    private func isolatedDefaults() throws -> UserDefaults {
        let suite = "test." + UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        addTeardownBlock { defaults.removePersistentDomain(forName: suite) }
        return defaults
    }

    func testLegacyAndRoundTrip() throws {
        let defaults = try isolatedDefaults()
        defaults.set("地点备注", forKey: "personal.label")
        defaults.set("西门", forKey: "personal.value")
        var library = PersonalLibrary.load(defaults)
        XCTAssertEqual(library.presets.count, 9)
        XCTAssertEqual(library.current.extras.first?.value, "西门")
        library.selected = library.presets[0].id
        library.presets[0].values["project"] = "项目甲"
        defaults.set(try JSONEncoder().encode(library), forKey: PersonalLibrary.key)
        let restored = PersonalLibrary.load(defaults)
        XCTAssertEqual(restored.selected, library.selected)
        XCTAssertEqual(restored.current.values["project"], "项目甲")
        XCTAssertEqual(restored.presets.last?.extras.first?.name, "地点备注")
    }

    func testManualAddressAndHiddenFields() throws {
        var p = try XCTUnwrap(
            PersonalLibrary.load(try isolatedDefaults()).presets.first { $0.templateID == "daily-moment" })
        p.coordinates = true
        XCTAssertTrue(p.needsLocation)
        XCTAssertTrue(p.stamp(time: "12:00", location: "34,108").text.contains("34,108"))
        p.values["address"] = "东门"
        p.hidden.insert("time")
        XCTAssertFalse(p.needsLocation)
        XCTAssertEqual(p.stamp(time: "12:00", location: "34,108").text, "拍摄地点  东门")
        p.hidden.insert("address")
        XCTAssertTrue(p.stamp(time: "12:00", location: "34,108").text.isEmpty)
    }

    func testAllTemplatesRender() throws {
        for p in PersonalLibrary.load(try isolatedDefaults()).presets {
            let stamp = p.stamp(time: "12:00", location: "")
            XCTAssertTrue(stamp.text.contains("12:00"))
            let overlay = PhotoStamp.preview(stamp)
            XCTAssertEqual(overlay.size, CGSize(width: 780, height: 1040))
            let original = UIGraphicsImageRenderer(size: CGSize(width: 240, height: 320)).image { ctx in
                UIColor.gray.setFill()
                ctx.fill(CGRect(x: 0, y: 0, width: 240, height: 320))
            }
            let stamped = PhotoStamp.render(original, stamp: stamp)
            XCTAssertNotNil(stamped.cgImage)
            XCTAssertNotEqual(
                stamped.pngData(),
                PhotoStamp.render(original, stamp: Stamp(text: "", layout: stamp.layout, title: "")).pngData()
            )
        }
    }

    func testJournalIsolation() throws {
        XCTAssertEqual(PhotoJournal.forOwner(nil).directory, PhotoJournal.personal.directory)
        XCTAssertNotEqual(PhotoJournal.forOwner("first").directory, PhotoJournal.forOwner("second").directory)
        let url = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: url) }
        let entry = JournalEntry(
            id: UUID(), date: Date(), preset: "项目", text: "项目 · KWC-" + String(repeating: "F", count: 32),
            thumbnail: Data())
        try JSONEncoder().encode(entry).write(to: url)
        XCTAssertNil(try PhotoJournal.personal.visibleEntry(url))
        XCTAssertEqual(try PhotoJournal.personal.read(url), entry)
    }

    func testJournalRoundTrip() throws {
        let root = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let journal = PhotoJournal(directory: root)
        XCTAssertTrue(try journal.files().isEmpty)
        let stamp = PersonalLibrary.load(try isolatedDefaults()).current.stamp(time: "12:00", location: "")
        let image = PhotoStamp.preview(stamp)
        let date = Date()
        try journal.record(image: image, stamp: stamp, date: date)
        try journal.record(image: image, stamp: stamp, date: date.addingTimeInterval(-60))
        let urls = try journal.files()
        XCTAssertEqual(urls.count, 2)
        let first = try journal.read(XCTUnwrap(urls.first))
        XCTAssertEqual(first.date, date)
        XCTAssertEqual(first.text, stamp.text)
        XCTAssertNotNil(UIImage(data: first.thumbnail))
    }

    @MainActor
    func testAuthorizedCameraSwitchAndZoom() async throws {
        try XCTSkipUnless(
            AVCaptureDevice.authorizationStatus(for: .video) == .authorized,
            "相机尚未授权，不自动触发权限弹窗")
        var result: CGSize?
        let stamp = PersonalLibrary.load(try isolatedDefaults()).current.stamp(time: "12:00", location: "")
        let camera = Camera { image in
            XCTAssertEqual(image.imageOrientation, .up)
            result = image.size
        }
        defer { camera.stop() }
        func waitUntil(_ condition: () -> Bool) async throws {
            for _ in 0..<100 {
                if condition() { return }
                try await Task.sleep(for: .milliseconds(50))
            }
            XCTFail(camera.message ?? "等待相机超时")
        }
        camera.start()
        try await waitUntil { camera.ready }
        XCTAssertFalse(camera.front)
        let factor = min(camera.maxZoom, 2)
        let point = CGPoint(x: 0.37, y: 0.56)
        camera.focus(at: point)
        camera.setZoom(factor)
        try await waitUntil { camera.zoom == factor }
        let back = try XCTUnwrap(camera.session.inputs.first as? AVCaptureDeviceInput)
        if back.device.isFocusPointOfInterestSupported
            && back.device.isFocusModeSupported(.continuousAutoFocus)
        {
            try await waitUntil { abs(back.device.focusPointOfInterest.x - point.x) < 0.02 }
        }
        XCTAssertEqual(back.device.videoZoomFactor, factor, accuracy: 0.01)
        func capture(_ orientation: UIInterfaceOrientation, wide: Bool) async throws {
            result = nil
            camera.rotationAngle = PreviewView.angle(for: orientation)
            camera.wide = wide
            camera.takePhoto(stamp: stamp, date: Date())
            camera.rotationAngle = 90
            try await waitUntil { result != nil }
            let actual = try XCTUnwrap(result)
            let target = PhotoStamp.previewSize(wide: wide, landscape: orientation.isLandscape)
            XCTAssertEqual(actual.width / actual.height, target.width / target.height, accuracy: 0.002)
            XCTAssertGreaterThan(min(actual.width, actual.height), 1000)
        }
        try await capture(.landscapeLeft, wide: false)
        try await capture(.landscapeRight, wide: true)
        camera.flip()
        try await waitUntil { camera.ready && camera.front }
        try await capture(.landscapeRight, wide: false)
        try await capture(.portrait, wide: true)
        camera.flip()
        try await waitUntil { camera.ready && !camera.front }
        XCTAssertEqual(camera.zoom, 1)
        XCTAssertEqual(back.device.videoZoomFactor, 1, accuracy: 0.01)
    }
}

final class EnterpriseTests: XCTestCase {
    func testHiddenJPEG() throws {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: CGSize(width: 720, height: 960), format: format).image {
            renderer in
            UIColor.gray.setFill()
            renderer.fill(CGRect(x: 0, y: 0, width: 720, height: 960))
            UIColor.red.setFill()
            renderer.fill(CGRect(x: 0, y: 0, width: 210, height: 200))
        }
        let payload = String(repeating: "ab09", count: 16)
        let data = try EnterpriseRenderer.jpeg(image, payload: payload)
        let (pixels, c) = try EnterpriseRenderer.pixels(XCTUnwrap(UIImage(data: data)))
        XCTAssertEqual(
            EnterpriseBridge.shared.watermark(
                data: pixels, width: Int32(c.width), height: Int32(c.height), payload: nil), payload)
        XCTAssertGreaterThan(pixels.bytes.load(fromByteOffset: 2, as: UInt8.self), 200)
        #if targetEnvironment(simulator)
            try data.write(to: URL.documentsDirectory.appending(path: "codec-vector.jpg"))
        #endif
    }
    func testRealSDK() throws {
        let root = URL.documentsDirectory.appending(path: "sdk-fixture")
        try XCTSkipUnless(
            FileManager.default.fileExists(atPath: root.appending(path: "engine.js").path), "未提供企业 SDK 测试资源")
        let doc = try Object.parse(
            Data(
                contentsOf: XCTUnwrap(
                    Bundle(for: Self.self).url(forResource: "Template", withExtension: "json"))))
        let context: Object = [
            "code": "KWC-" + String(repeating: "3", count: 32), "timestamp": 1_732_000_000_000,
            "timeZone": "Asia/Shanghai", "fields": ["note": "中文现场记录"],
        ]
        let image = try EnterpriseRenderer().overlay(
            document: doc, context: context, size: CGSize(width: 1080, height: 1440), directory: root)
        XCTAssertGreaterThan(try XCTUnwrap(image.pngData()).count, 10000)
    }
}

extension EnterpriseTests {
    #if DEBUG
        func testLocalHTTPTransport() async throws {
            let marker = URL.documentsDirectory.appending(path: "kw-http-probe-once")
            try XCTSkipUnless(FileManager.default.fileExists(atPath: marker.path), "需指定一次性局域网测试服务")
            let address = try String(contentsOf: marker, encoding: .utf8)
            try FileManager.default.removeItem(at: marker)
            let request = try EnterpriseProtocol.endpoint(address)
            XCTAssertTrue(request.hasPrefix("http://"))
            let (data, _) = try await EnterpriseTransport().send(request, "/api/test-http", limit: 128)
            XCTAssertEqual(data, Data("kw-local-test".utf8))
        }
    #endif

    func testProtocolBoundaries() throws {
        XCTAssertThrowsError(try EnterpriseProtocol.endpoint("http://example.org"))
        for host in ["10.example.org", "10.0.0.1.example.org", "192.168.256.1", "10.01.0.1", "10.0.0.1@host"] {
            XCTAssertThrowsError(try EnterpriseProtocol.endpoint("http://" + host))
        }
        #if DEBUG
            let server = "http://10.10.1.10:8787"
            XCTAssertEqual(try EnterpriseProtocol.endpoint(server + "/"), server)
            let qr = "kwc-enterprise://bind?server=http%3A%2F%2F10.10.1.10%3A8787&ticket=" + String(repeating: "x", count: 48)
            XCTAssertEqual(try EnterpriseProtocol.binding(qr).0, server)
        #endif
        XCTAssertThrowsError(try EnterpriseProtocol.endpoint("https://user@example.org"))
        XCTAssertThrowsError(try EnterpriseProtocol.check("bad"))
        let point = CLLocation(
            coordinate: .init(latitude: 39.9, longitude: 116.4), altitude: 0, horizontalAccuracy: 10,
            verticalAccuracy: 10, timestamp: Date())
        let spec: Object = ["type": "circle", "center": [116.406, 39.901], "radiusMeters": 500]
        XCTAssertNoThrow(try EnterpriseProtocol.fence(spec, location: point, precise: true))
        XCTAssertThrowsError(try EnterpriseProtocol.fence(spec, location: point, precise: false))
        XCTAssertThrowsError(try LeaseClock.now(["boot": "other"]))
    }
    private final class LocalTransport: EnterpriseTransport {
        var failure: Error?
        var expireAccessOnce = false
        override func destination(for url: URL) throws -> URL {
            if let failure { throw failure }
            if expireAccessOnce && url.path == "/api/client/config" {
                expireAccessOnce = false
                throw ClientError("访问令牌过期", 401)
            }
            let port = try String(
                contentsOf: URL.documentsDirectory.appending(path: "localhost-test-port"), encoding: .utf8
            )
            guard url.host == "kwc-fixture.invalid",
                let number = UInt16(port.trimmingCharacters(in: .whitespacesAndNewlines)),
                let local = URL(string: "http://127.0.0.1:\(number)" + url.path)
            else { throw URLError(.badURL) }
            return local
        }
        #if !targetEnvironment(simulator)
            // A host-side test relay only forwards requests to the isolated loopback fixture.
            override func download(_ request: URLRequest) async throws -> (URL, URLResponse) {
                let docs = URL.documentsDirectory
                let url = try XCTUnwrap(request.url)
                let id = UUID().uuidString
                let file = docs.appending(path: "kw-request.json")
                let reply = docs.appending(path: "kw-response.json")
                defer {
                    try? FileManager.default.removeItem(at: file)
                    try? FileManager.default.removeItem(at: reply)
                }
                let object: Object = [
                    "id": id, "path": url.path, "headers": request.allHTTPHeaderFields ?? [:],
                    "body": request.httpBody?.base64EncodedString() ?? "",
                    "method": request.httpMethod ?? "GET",
                ]
                try object.save(file)
                for _ in 0..<450 {
                    if let bytes = try? Data(contentsOf: reply), let value = try? Object.parse(bytes),
                        value.text("id") == id
                    {
                        let temp = URL.temporaryDirectory.appending(path: id)
                        try XCTUnwrap(Data(base64Encoded: value.text("body"))).write(to: temp)
                        return (
                            temp,
                            try XCTUnwrap(
                                HTTPURLResponse(
                                    url: url, statusCode: Int(value.number("status")), httpVersion: nil,
                                    headerFields: value["headers"] as? [String: String]))
                        )
                    }
                    try await Task.sleep(for: .milliseconds(100))
                }
                throw URLError(.timedOut)
            }
        #endif
    }
    @MainActor func testLocalServerRoundTrip() async throws {
        let docs = URL.documentsDirectory
        try XCTSkipUnless(
            FileManager.default.fileExists(atPath: docs.appending(path: "localhost-test-port").path),
            "需要隔离后台")
        try requireClient(EnterpriseProtocol.namespace == ".tests")
        #if !targetEnvironment(simulator)
            defer {
                for name in ["localhost-test-port", "localhost-test-password", "localhost-test-ticket"] {
                    try? FileManager.default.removeItem(at: docs.appending(path: name))
                }
            }
        #endif
        let sdk = docs.appending(path: "sdk-fixture")
        if FileManager.default.fileExists(atPath: sdk.path),
            !FileManager.default.fileExists(atPath: EnterpriseProtocol.assets.path)
        {
            try EnterpriseProtocol.create(EnterpriseProtocol.root)
            try FileManager.default.copyItem(at: sdk, to: EnterpriseProtocol.assets)
        }
        let transport = LocalTransport()
        let store = EnterpriseStore(transport: transport)
        let host = "https://kwc-fixture.invalid"
        try XCTSkipIf(store.bound && store.server != host)
        let ticketFile = docs.appending(path: "localhost-test-ticket")
        let reviewRequired = FileManager.default.fileExists(atPath: ticketFile.path)
        if reviewRequired {
            let ticket = try String(contentsOf: ticketFile, encoding: .utf8)
            let url = "kwc-enterprise://bind?server=https%3A%2F%2Fkwc-fixture.invalid&ticket=" + ticket
            let generator = try XCTUnwrap(CIFilter(name: "CIQRCodeGenerator"))
            generator.setValue(Data(url.utf8), forKey: "inputMessage")
            let code = try XCTUnwrap(generator.outputImage).transformed(by: .init(scaleX: 8, y: 8))
            let image = try XCTUnwrap(CIContext().createCGImage(code, from: code.extent))
            let request = VNDetectBarcodesRequest()
            request.symbologies = [.qr]
            try VNImageRequestHandler(cgImage: image).perform([request])
            let binding = try EnterpriseProtocol.binding(
                XCTUnwrap(request.results?.first?.payloadStringValue))
            try await store.activate(
                binding.0, username: "", password: "", ticket: binding.1, authorized: true)
        } else {
            let password = try String(
                contentsOf: docs.appending(path: "localhost-test-password"), encoding: .utf8)
            try await store.activate(
                host, username: "worker", password: password, ticket: nil, authorized: true)
        }
        XCTAssertTrue(store.enabled)
        XCTAssertFalse(store.blocked)
        let previousRefresh = store.state.text("refresh")
        transport.expireAccessOnce = true
        await store.sync()
        XCTAssertTrue(previousRefresh != store.state.text("refresh"))
        XCTAssertTrue(store.enabled && !store.blocked)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let window = UIWindow(windowScene: scene)
        let location = CaptureLocation()
        let library = PersonalLibrary.load()
        let screens: [AnyView] = [
            AnyView(EnterpriseView(store: store, location: location)),
            AnyView(EnterpriseView(store: store, location: location, focusSection: "sync")),
            AnyView(EnterpriseView(store: store, location: location, focusSection: "watermark")),
            AnyView(EnterprisePicker(store: store, choose: { _ in })),
            AnyView(
                NavigationStack {
                    Preferences(
                        page: .settings, path: .constant([]), library: .constant(library), enterprise: store,
                        location: location, service: .constant(false))
                }),
        ]
        for screen in screens {
            let controller = UIHostingController(rootView: screen)
            window.rootViewController = controller
            window.isHidden = false
            try await Task.sleep(for: .milliseconds(300))
            XCTAssertTrue(controller.view.bounds.width > 0)
            let rendered = UIGraphicsImageRenderer(bounds: controller.view.bounds).image { _ in
                controller.view.drawHierarchy(in: controller.view.bounds, afterScreenUpdates: true)
            }
            XCTAssertGreaterThan(try XCTUnwrap(rendered.pngData()).count, 10000)
        }
        window.isHidden = true
        let count = store.remaining
        XCTAssertGreaterThan(count, 0)
        let restored = EnterpriseStore(transport: transport)
        XCTAssertEqual(restored.template.text("id"), store.templateID)
        XCTAssertEqual(restored.remaining, count)
        let point = CLLocation(
            coordinate: .init(latitude: 39.9, longitude: 116.4), altitude: 0, horizontalAccuracy: 10,
            verticalAccuracy: 10, timestamp: Date())
        transport.failure = URLError(.notConnectedToInternet)
        let shot = try await store.prepare(location: point, precise: true)
        XCTAssertEqual(store.remaining, count - 1)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: CGSize(width: 1440, height: 1080), format: format).image {
            renderer in
            UIColor.brown.setFill()
            renderer.fill(CGRect(x: 0, y: 0, width: 1440, height: 1080))
        }
        let (_, jpeg) = try shot.process(image)
        XCTAssertEqual(UIImage(data: jpeg)?.size, image.size)
        try store.inventory()
        XCTAssertTrue(store.pending.contains { $0.digest == jpeg.digest })
        do {
            try await store.unbind()
            XCTFail("不能丢弃待上传照片")
        } catch { XCTAssertTrue(store.bound) }
        await store.sync()
        XCTAssertFalse(store.pending.isEmpty)
        transport.failure = nil
        await store.sync()
        if reviewRequired {
            XCTAssertTrue(
                store.pending.contains { $0.status == "review" && $0.digest == jpeg.digest }, store.notice)
            try await Task.sleep(for: .seconds(1))
            await store.sync()
        }
        XCTAssertTrue(
            store.records.contains { $0.digest == jpeg.digest && $0.status == "synced" }, store.notice)
        XCTAssertTrue(store.pending.isEmpty, store.notice)
        let queue = EnterpriseQueue()
        let saved = try queue.read(queue.root.appending(path: shot.ticket.text("id") + ".plist"))
        XCTAssertTrue(saved.hasReceipt)
        XCTAssertEqual(saved.jpeg, jpeg)
        XCTAssertEqual(EnterpriseStore().pending.count, 0)
        transport.failure = ClientError("拒绝访问", 403)
        await store.sync()
        XCTAssertTrue(store.blocked)
        let restarted = EnterpriseStore(transport: transport)
        XCTAssertTrue(restarted.blocked)
        XCTAssertEqual(restarted.remaining, 0)
        transport.failure = URLError(.notConnectedToInternet)
        do {
            _ = try await restarted.prepare(location: point, precise: true)
            XCTFail("明确拒绝后离线不能恢复授权")
        } catch { XCTAssertTrue(restarted.blocked) }
        transport.failure = nil
        await restarted.sync()
        XCTAssertFalse(restarted.blocked, restarted.notice)
        try await restarted.unbind()
        XCTAssertFalse(restarted.bound)
    }
}

extension EnterpriseTests {
    func testRetryAndReceiptIntegrity() throws {
        let root = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let queue = EnterpriseQueue(root: root)
        let original = Data("original".utf8)
        let code = "KWC-" + String(repeating: "A", count: 32)
        var item = EnterpriseReceipt(
            id: code, owner: "owner", capturedAt: "date", deadline: "deadline", digest: original.digest,
            location: "{}", hidden: false, width: 1, height: 1, grant: "", jpeg: original)
        try queue.write(item)
        let file = try XCTUnwrap(queue.files().first)
        item = try queue.read(file)
        XCTAssertThrowsError(try item.confirm(["id": code, "syncAcknowledged": true, "sha256": "wrong"]))
        XCTAssertThrowsError(try item.confirm(["id": code, "sha256": original.digest]))
        XCTAssertThrowsError(
            try item.confirm(["id": "other", "syncAcknowledged": true, "sha256": original.digest]))
        item.status = "failed"
        try queue.write(item)
        XCTAssertEqual(try queue.read(file).jpeg, original)
        try item.confirm(["id": code, "sha256": original.digest, "syncAcknowledged": true])
        try queue.write(item)
        XCTAssertTrue(try queue.read(file).hasReceipt)
        XCTAssertEqual(try queue.read(file).jpeg, original)
        XCTAssertTrue(try queue.summary(owner: "other").isEmpty)
        XCTAssertThrowsError(try queue.release(code: code, owner: "other", album: original))
        XCTAssertThrowsError(try queue.release(code: code, owner: "owner", album: Data()))
        try queue.release(code: code, owner: "owner", album: original)
        XCTAssertTrue(try queue.read(file, includeImage: false).hasReceipt)
        XCTAssertFalse(FileManager.default.fileExists(atPath: root.appending(path: code + ".jpg").path))
    }
}
extension PersonalTests {
    func testFolderCyclesAndSafeRemoval() throws {
        var library = PersonalLibrary.load(try isolatedDefaults())
        let parent = PresetDirectory(name: "工程")
        let child = PresetDirectory(name: "施工", parent: parent.id)
        library.folders = [parent, child, PresetDirectory(name: "施工")]
        library.presets[0].folder = parent.id
        library.moveFolder(parent.id, to: child.id)
        XCTAssertEqual(library.path(child.id), "工程 / 施工")
        library.removeFolder(parent)
        XCTAssertEqual(library.path(child.id), "施工 (2)")
        XCTAssertNil(library.presets[0].folder)
    }
}

extension PersonalTests {
    func testCameraFramingAndEditProtection() throws {
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        let original = UIGraphicsImageRenderer(size: CGSize(width: 360, height: 480), format: f).image {
            ctx in
            UIColor.red.setFill()
            ctx.fill(CGRect(x: 0, y: 0, width: 360, height: 480))
        }
        XCTAssertEqual(PhotoStamp.frame(original, wide: true).size, CGSize(width: 270, height: 480))
        XCTAssertEqual(PhotoStamp.frame(original, wide: false).size, original.size)
        for direction: UIImage.Orientation in [.left, .right, .leftMirrored, .rightMirrored] {
            let rotated = UIImage(cgImage: try XCTUnwrap(original.cgImage), scale: 1, orientation: direction)
            let framed = PhotoStamp.frame(rotated, wide: true, landscape: true)
            XCTAssertEqual(framed.size, CGSize(width: 480, height: 270))
            XCTAssertEqual(framed.imageOrientation, .up)
            XCTAssertEqual(
                PhotoStamp.frame(rotated, wide: false, landscape: true).size, CGSize(width: 480, height: 360))
        }
        let edits = Adjustments(
            rotation: 1, mirror: true, mono: true, ratio: 0, brightness: 0.1, contrast: 1.2)
        XCTAssertEqual(edits.render(original)?.size, CGSize(width: 480, height: 360))
        XCTAssertEqual(Adjustments(ratio: 1).render(original)?.size, CGSize(width: 360, height: 360))
        let item = JournalEntry(
            id: UUID(), date: Date(), preset: "企业", text: "", thumbnail: Data(), code: "KWC")
        XCTAssertThrowsError(try Album.saveCopy(original, source: item))
    }
    func testAllPreviewResources() throws {
        for name in ["site_preview"] + (0..<8).map({ "scene_" + String($0) }) {
            let url = try XCTUnwrap(Bundle.main.url(forResource: name, withExtension: "webp"))
            XCTAssertNotNil(UIImage(contentsOfFile: url.path))
        }
        for name in ["LICENSE", "LICENSE-EXCEPTION", "NOTICE"] {
            XCTAssertNotNil(Bundle.main.url(forResource: name, withExtension: nil))
        }
    }
    @MainActor func testPageRendering() throws {
        let library = PersonalLibrary.load(try isolatedDefaults())
        let store = EnterpriseStore()
        let location = CaptureLocation()
        var pages: [(String, AnyView)] = [
            ("enterprise", AnyView(EnterpriseView(store: store, location: location))),
            (
                "about",
                AnyView(
                    Preferences(
                        page: .about, path: .constant([]), library: .constant(library), enterprise: store,
                        location: location, service: .constant(false)))
            ),
            ("templates", AnyView(TemplateGrid(library: .constant(library)))),
            (
                "settings",
                AnyView(
                    Preferences(
                        page: .settings, path: .constant([]), library: .constant(library),
                        enterprise: store, location: location, service: .constant(false)))
            ),
            ("editor", AnyView(PresetSheet(draft: library.selecting(library.presets[0].id)) { _ in })),
            ("presets", AnyView(PresetFolders(library: .constant(library)))),
            (
                "theme",
                AnyView(
                    Preferences(
                        page: .theme, path: .constant([]), library: .constant(library), enterprise: store,
                        location: location, service: .constant(false)))
            ),
        ]
        for page in [Page.camera, .location, .privacy, .licenses] {
            pages.append(
                (
                    String(describing: page),
                    AnyView(
                        Preferences(
                            page: page, path: .constant([]), library: .constant(library),
                            enterprise: store, location: location, service: .constant(false)))
                ))
        }
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let journal = PhotoJournal(directory: folder)
        let sample = try XCTUnwrap(
            UIImage(
                contentsOfFile: XCTUnwrap(Bundle.main.path(forResource: "site_preview", ofType: "webp"))))
        try journal.record(
            image: sample, stamp: library.current.stamp(time: "12:00", location: ""), date: Date())
        let item = try journal.read(XCTUnwrap(journal.files().first))
        pages.append(("gallery", AnyView(JournalView(journal: journal, enterprise: store))))
        pages.append(
            (
                "detail",
                AnyView(
                    Viewer(
                        item: item, items: [item], current: .constant(item.id), share: {}, remove: {},
                        reload: {}))
            ))
        pages.append(("photo-editor", AnyView(PhotoEdit(original: sample, item: item, done: {}))))
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let window = UIWindow(windowScene: scene)
        defer { window.isHidden = true }
        for (name, page) in pages {
            let host = UIHostingController(rootView: NavigationStack { page }.tint(.primary))
            window.rootViewController = host
            window.isHidden = false
            host.view.layoutIfNeeded()
            RunLoop.main.run(until: Date().addingTimeInterval(0.25))
            let renderer = UIGraphicsImageRenderer(bounds: host.view.bounds)
            let image = renderer.image { _ in
                host.view.drawHierarchy(in: host.view.bounds, afterScreenUpdates: true)
            }
            let data = try XCTUnwrap(image.pngData())
            XCTAssertGreaterThan(data.count, 10000)
            #if targetEnvironment(simulator)
                try data.write(to: URL.documentsDirectory.appending(path: "ui-" + name + ".png"))
            #endif
        }
    }
}

extension PersonalTests {
    @MainActor func testSceneRotation() async throws {
        guard AVCaptureDevice.authorizationStatus(for: .video) == .authorized else {
            throw XCTSkip("需要已授权相机")
        }
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let old = scene.windows.first(where: { $0.isKeyWindow })
        let window = UIWindow(windowScene: scene)
        let defaults = try isolatedDefaults()
        let store = EnterpriseStore()
        func screen(_ phase: ScenePhase) -> some View {
            CameraScreen(enterprise: store, preferences: defaults).defaultAppStorage(defaults).environment(
                \.scenePhase, phase)
        }
        let host = UIHostingController(rootView: screen(.active))
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait))
            window.isHidden = true
            old?.makeKeyAndVisible()
        }
        func preview(_ view: UIView) -> PreviewView? {
            if let p = view as? PreviewView { return p }
            for child in view.subviews { if let p = preview(child) { return p } }
            return nil
        }
        for (mask, angle) in [
            (UIInterfaceOrientationMask.landscapeLeft, CGFloat(180)), (.landscapeRight, 0.0),
            (.portrait, 90.0),
        ] {
            scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
                XCTFail(error.localizedDescription)
            }
            for _ in 0..<50 {
                try await Task.sleep(for: .milliseconds(100))
                if let p = preview(host.view), p.camera?.ready == true, p.camera?.rotationAngle == angle,
                    (p.bounds.width > p.bounds.height) == (angle != 90)
                {
                    break
                }
            }
            try await Task.sleep(for: .milliseconds(400))
            let p = try XCTUnwrap(preview(host.view))
            XCTAssertEqual(p.preview.connection?.videoRotationAngle, angle)
            XCTAssertEqual(p.bounds.width / p.bounds.height, angle == 90 ? 0.75 : 4.0 / 3.0, accuracy: 0.01)
            XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled)
            XCTAssertGreaterThan(p.bounds.height, 180)
            defaults.set(true, forKey: "camera.wide")
            try await Task.sleep(for: .milliseconds(350))
            let wide = try XCTUnwrap(preview(host.view))
            XCTAssertEqual(
                wide.bounds.width / wide.bounds.height, angle == 90 ? 9.0 / 16 : 16.0 / 9, accuracy: 0.01)
            defaults.set(false, forKey: "camera.wide")
            try await Task.sleep(for: .milliseconds(250))
        }
        let camera = try XCTUnwrap(preview(host.view)?.camera)
        host.rootView = screen(.background)
        for _ in 0..<50 {
            try await Task.sleep(for: .milliseconds(100))
            if !camera.session.isRunning { break }
        }
        XCTAssertFalse(camera.session.isRunning)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)
        host.rootView = screen(.active)
        for _ in 0..<50 {
            try await Task.sleep(for: .milliseconds(100))
            if camera.ready { break }
        }
        XCTAssertTrue(camera.ready)
        XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled)
    }
}
extension PersonalTests {
    @MainActor func testOptInPhotoLibraryRoundTrip() async throws {
        try requireClient(EnterpriseProtocol.namespace == ".tests")
        let deletion = URL.documentsDirectory.appending(path: "kw-delete-once")
        let remove = FileManager.default.fileExists(atPath: deletion.path)
        let trigger = remove ? deletion : URL.documentsDirectory.appending(path: "kw-test-photo-once")
        try XCTSkipUnless(FileManager.default.fileExists(atPath: trigger.path), "需要明确启用一张相册合成图测试")
        try FileManager.default.removeItem(at: trigger)
        try XCTSkipUnless(PHPhotoLibrary.authorizationStatus(for: .readWrite) == .authorized, "需要现有相册授权")
        let journal = PhotoJournal.personal
        let run = UUID().uuidString
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let sample = UIGraphicsImageRenderer(size: CGSize(width: 1280, height: 720), format: format).image {
            ctx in
            UIColor.darkGray.setFill()
            ctx.fill(CGRect(x: 0, y: 0, width: 1280, height: 720))
            ("KWatermarkCam · 横屏测试样本 · 可删除" as NSString).draw(
                at: CGPoint(x: 100, y: 300),
                withAttributes: [.font: UIFont.boldSystemFont(ofSize: 45), .foregroundColor: UIColor.white])
        }
        let source = JournalEntry(id: UUID(), date: Date(), preset: "测试", text: run, thumbnail: Data())
        let expected = try await Album.publish(sample, source: source, journal: journal)
        let entry = try XCTUnwrap(try journal.files().map { try journal.read($0) }.first { $0.text == run })
        let actual = try await Album.data(entry)
        XCTAssertEqual(expected.digest, actual.digest)
        let share = try ShareBatch()
        try share.append(entry, actual)
        XCTAssertEqual(try Data(contentsOf: XCTUnwrap(share.files.first)).digest, expected.digest)
        XCTAssertEqual(UIImage(data: actual)?.size, sample.size)
        if remove {
            try requireClient(entry.text == run && expected.digest == actual.digest)
            let identifier = try XCTUnwrap(entry.asset)
            try await Album.delete([entry], journal: journal, store: EnterpriseStore())
            XCTAssertEqual(PHAsset.fetchAssets(withLocalIdentifiers: [identifier], options: nil).count, 0)
            XCTAssertFalse(
                try journal.files().contains { $0.lastPathComponent.contains(entry.id.uuidString) })
        }
    }
}

extension PersonalTests {
    @MainActor func testViewerGestures() throws {
        let view = PhotoScroll(frame: CGRect(x: 0, y: 0, width: 360, height: 480))
        view.picture.image = UIGraphicsImageRenderer(size: CGSize(width: 400, height: 300)).image { _ in }
        view.setNeedsLayout()
        view.layoutIfNeeded()
        XCTAssertEqual(view.picture.frame.height, 270, accuracy: 1)
        XCTAssertEqual(view.contentInset.top, 105, accuracy: 1)
        let swipe = try XCTUnwrap(
            view.gestureRecognizers?.compactMap { $0 as? UISwipeGestureRecognizer }.first)
        XCTAssertTrue(view.gestureRecognizerShouldBegin(swipe))
        view.toggleZoom(at: CGPoint(x: 180, y: 135), animated: false)
        XCTAssertEqual(view.zoomScale, 2.5, accuracy: 0.01)
        XCTAssertFalse(view.gestureRecognizerShouldBegin(swipe))
        view.toggleZoom(at: .zero, animated: false)
        XCTAssertEqual(view.zoomScale, 1)
        view.bounds.size = CGSize(width: 640, height: 360)
        view.layoutIfNeeded()
        XCTAssertEqual(view.picture.frame.width, 480, accuracy: 1)
        XCTAssertEqual(view.contentInset.left, 80, accuracy: 1)
    }

    @MainActor func testCurrentLocationFence() async throws {
        let location = CaptureLocation()
        try XCTSkipUnless(location.authorized && location.precise, "需要现有精确定位权限")
        location.setEnabled(true)
        defer { location.setEnabled(false) }
        for _ in 0..<150 {
            if let point = location.fix,
                point.horizontalAccuracy > 0 && point.horizontalAccuracy <= 100
                    && abs(point.timestamp.timeIntervalSinceNow) < 60
            {
                let lon = point.coordinate.longitude
                let lat = point.coordinate.latitude
                let fence: Object = ["type": "circle", "center": [lon, lat], "radiusMeters": 3000]
                try EnterpriseProtocol.fence(fence, location: point, precise: location.precise)
                let outside: Object = [
                    "type": "circle", "center": [lon + 0.2, lat + 0.2], "radiusMeters": 100,
                ]
                XCTAssertThrowsError(try EnterpriseProtocol.fence(outside, location: point, precise: true))
                let polygon: Object = [
                    "type": "polygon",
                    "points": [
                        [lon - 0.04, lat - 0.04], [lon + 0.04, lat - 0.04], [lon + 0.04, lat + 0.04],
                        [lon - 0.04, lat + 0.04],
                    ],
                ]
                try EnterpriseProtocol.fence(polygon, location: point, precise: true)
                return
            }
            try await Task.sleep(for: .milliseconds(100))
        }
        throw XCTSkip("真机未获得有效定位")
    }

    @MainActor func testBindingScannerFeedback() {
        let scanner = BindingScanner.Coordinator()
        var messages: [String] = []
        var accepted = 0
        scanner.report = { messages.append($0) }
        scanner.accept = { _ in accepted += 1 }
        let tail = "%3A%2F%2Fcamera.example.org&ticket=" + String(repeating: "x", count: 48)
        let prefix = "kwc-enterprise://bind?server="
        scanner.receive("https://example.org")
        scanner.receive(prefix + "http" + tail)
        XCTAssertEqual(messages.count, 2)
        XCTAssertTrue(messages.last?.contains("HTTPS") == true)
        XCTAssertEqual(accepted, 0)
        scanner.receive(prefix + "https" + tail)
        scanner.receive(prefix + "https" + tail)
        XCTAssertEqual(accepted, 1)
    }

    @MainActor func testOpticalBinding() async throws {
        try XCTSkipUnless(
            AVCaptureDevice.authorizationStatus(for: .video) == .authorized
                && DataScannerViewController.isSupported && DataScannerViewController.isAvailable,
            "无扫码权限或设备支持")
        let marker = URL.documentsDirectory.appending(path: "kw-optical-once")
        try XCTSkipUnless(FileManager.default.fileExists(atPath: marker.path), "需要外部测试二维码")
        try FileManager.default.removeItem(at: marker)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let window = UIWindow(windowScene: scene)
        let old = scene.windows.first(where: { $0.isKeyWindow })
        var received = false
        let host = UIHostingController(
            rootView: BindingScanner { text in
                if let (domain, ticket) = try? EnterpriseProtocol.binding(text),
                    domain == "https://kwc-fixture.invalid", ticket == String(repeating: "x", count: 48)
                {
                    received = true
                }
            })
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            window.isHidden = true
            old?.makeKeyAndVisible()
        }
        for _ in 0..<450 {
            if received { return }
            try await Task.sleep(for: .milliseconds(100))
        }
        throw XCTSkip("相机未看到指定测试二维码")
    }
}

@MainActor private final class SceneCaptureProbe: NSObject {
    var stopped = false
    var resumed = false
    var captured = false
    lazy var camera = Camera { [weak self] image in self?.captured = image.size.height > 1000 }
    @objc func deactivate(_ notification: Notification) { camera.stop() }
    @objc func background(_ notification: Notification) { stopped = !camera.ready }
    @objc func activate(_ notification: Notification) {
        resumed = stopped
        camera.start()
    }
}

extension PersonalTests {
    @MainActor func testRealForegroundRecovery() async throws {
        let marker = URL.documentsDirectory.appending(path: "kw-background-once")
        try XCTSkipUnless(FileManager.default.fileExists(atPath: marker.path), "需要主机切换前后台")
        try FileManager.default.removeItem(at: marker)
        try XCTSkipUnless(AVCaptureDevice.authorizationStatus(for: .video) == .authorized)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let old = scene.windows.first(where: { $0.isKeyWindow })
        let window = UIWindow(windowScene: scene)
        let probe = SceneCaptureProbe()
        let camera = probe.camera
        let finder = PreviewView()
        finder.attach(camera)
        let controller = UIViewController()
        controller.view = finder
        window.rootViewController = controller
        window.makeKeyAndVisible()
        let center = NotificationCenter.default
        center.addObserver(
            probe, selector: #selector(SceneCaptureProbe.deactivate(_:)),
            name: UIScene.willDeactivateNotification, object: scene)
        center.addObserver(
            probe, selector: #selector(SceneCaptureProbe.background(_:)),
            name: UIScene.didEnterBackgroundNotification, object: scene)
        center.addObserver(
            probe, selector: #selector(SceneCaptureProbe.activate(_:)), name: UIScene.didActivateNotification,
            object: scene)
        defer {
            center.removeObserver(probe)
            camera.stop()
            window.isHidden = true
            old?.makeKeyAndVisible()
        }
        camera.start()
        for _ in 0..<100 {
            if camera.ready { break }
            try await Task.sleep(for: .milliseconds(100))
        }
        XCTAssertTrue(camera.ready)
        NSLog("KWC_READY_TO_BACKGROUND")
        for _ in 0..<300 {
            if probe.resumed && camera.ready { break }
            try await Task.sleep(for: .milliseconds(100))
        }
        XCTAssertTrue(probe.stopped)
        XCTAssertTrue(probe.resumed)
        XCTAssertTrue(camera.session.isRunning)
        XCTAssertTrue(finder.preview.connection?.isActive == true)
        let stamp = PersonalLibrary.load(try isolatedDefaults()).current.stamp(time: "12:00", location: "")
        camera.takePhoto(stamp: stamp, date: Date())
        for _ in 0..<100 {
            if probe.captured { break }
            try await Task.sleep(for: .milliseconds(100))
        }
        XCTAssertTrue(probe.captured)
    }
}
