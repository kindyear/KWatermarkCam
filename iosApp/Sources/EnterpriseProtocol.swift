import CoreLocation
import CryptoKit
import Foundation
import Security
import WatermarkShared

typealias Object = [String: Any]
struct ClientError: LocalizedError {
    let reason: String
    var status = 0
    var errorDescription: String? { reason }
    init(_ reason: String, _ status: Int = 0) {
        self.reason = reason
        self.status = status
    }
}
func requireClient(_ condition: Bool, _ message: String = "企业数据格式不正确") throws {
    if !condition { throw ClientError(message) }
}
extension Dictionary where Key == String, Value == Any {
    func text(_ key: String) -> String { self[key] as? String ?? "" }
    func object(_ key: String) -> Object { self[key] as? Object ?? [:] }
    func list(_ key: String) -> [Object] { self[key] as? [Object] ?? [] }
    func number(_ key: String) -> Double { (self[key] as? NSNumber)?.doubleValue ?? 0 }
    func encoded() throws -> Data { try JSONSerialization.data(withJSONObject: self, options: .sortedKeys) }
    func save(_ file: URL) throws {
        try encoded().write(to: file, options: [.atomic, .completeFileProtection])
    }
    static func parse(_ data: Data) throws -> Object {
        guard let value = try JSONSerialization.jsonObject(with: data) as? Object else {
            throw ClientError("企业响应格式错误")
        }
        return value
    }
    func required(_ key: String) throws -> String {
        guard !text(key).isEmpty else { throw ClientError("未收到必要字段 " + key) }
        return text(key)
    }
}
extension Data {
    var digest: String { SHA256.hash(data: self).map { String(format: "%02x", $0) }.joined() }
}
enum EnterpriseProtocol {
    static let version = 7
    static let engine = "kwc-vector-1.1.0"
    static let namespace: String = {
        #if DEBUG
            if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {
                return ".tests"
            }
        #endif
        return ""
    }()
    static var root: URL { URL.applicationSupportDirectory.appending(path: "Enterprise-v1" + namespace) }
    static var assets: URL { root.appending(path: "assets") }
    static func create(_ url: URL) throws {
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        var path = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try path.setResourceValues(values)
    }
    static func allowsLocalHTTP(_ host: String) -> Bool {
        #if DEBUG
            if host == "localhost" || host == "127.0.0.1" { return true }
            let parts = host.split(separator: ".", omittingEmptySubsequences: false)
            guard parts.count == 4, parts.allSatisfy({ part in
                guard let n = UInt8(part) else { return false }
                return String(n) == part
            }) else { return false }
            return parts[0] == "10" || (parts[0] == "192" && parts[1] == "168")
        #else
            return false
        #endif
    }

    static func endpoint(_ input: String) throws -> String {
        guard let url = URLComponents(string: input.trimmingCharacters(in: .whitespacesAndNewlines)),
            let scheme = url.scheme?.lowercased(), let host = url.host, !host.isEmpty,
            url.user == nil, url.password == nil, url.query == nil, url.fragment == nil,
            ["", "/"].contains(url.path), let value = url.string
        else { throw ClientError("请输入 HTTPS 企业服务域名") }
        guard scheme == "https" || (scheme == "http" && allowsLocalHTTP(host)) else {
            throw ClientError("请使用 HTTPS 地址，只有调试版允许指定局域网地址使用 HTTP")
        }
        return value.hasSuffix("/") ? String(value.dropLast()) : value
    }
    static func binding(_ code: String) throws -> (String, String) {
        guard let url = URLComponents(string: code), url.scheme == "kwc-enterprise", url.host == "bind",
            let server = url.queryItems?.first(where: { $0.name == "server" })?.value,
            let ticket = url.queryItems?.first(where: { $0.name == "ticket" })?.value,
            (32...200).contains(ticket.count)
        else { throw ClientError("已识别二维码，请使用企业控制台生成的绑定码") }
        return (try endpoint(server), ticket)
    }
    static func date(_ value: String) throws -> Date {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        guard let d = f.date(from: value) ?? ISO8601DateFormatter().date(from: value) else {
            throw ClientError("授权时间无效")
        }
        return d
    }
    static func iso(_ date: Date) -> String {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f.string(from: date)
    }
    static func check(_ code: String) throws {
        try requireClient(
            code.range(of: "^KWC-[0-9A-F]{32}$", options: .regularExpression) != nil && code.count == 36,
            "拍摄编号无效")
    }
    static func fence(_ fence: Object, location: CLLocation, precise: Bool) throws {
        if fence.isEmpty { return }
        let maxAccuracy = fence["maxAccuracyMeters"] as? Double ?? 100
        try requireClient(
            precise && location.sourceInformation?.isSimulatedBySoftware != true
                && location.horizontalAccuracy > 0 && location.horizontalAccuracy <= maxAccuracy
                && abs(location.timestamp.timeIntervalSinceNow) <= 120, "请开启精确位置并等待定位稳定")
        let circle = fence.text("type") == "circle"
        let points = circle ? [fence["center"] as? [Double] ?? []] : fence["points"] as? [[Double]] ?? []
        try requireClient(
            points.allSatisfy { $0.count == 2 } && points.count <= 5000
                && EnterpriseBridge.shared.contains(
                    type: fence.text("type"),
                    coordinates: points.flatMap { $0 }.map { KotlinDouble(value: $0) },
                    radius: fence.number("radiusMeters"), lng: location.coordinate.longitude,
                    lat: location.coordinate.latitude),
            "不在项目电子围栏内")
    }
    static func manifest() throws -> [Object] {
        guard let url = Bundle.main.url(forResource: "manifest", withExtension: "json") else {
            throw ClientError("缺少绘制资源清单")
        }
        let entries = try Object.parse(Data(contentsOf: url)).list("assets")
        try requireClient(entries.count == 4)
        return entries
    }
    static func validate(_ package: Object, user: String) throws {
        let spec = package.object("protocol")
        try requireClient(
            spec.text("engineVersion") == engine && package.object("user").text("id") == user
                && package["templates"] is [Object] && package["projects"] is [Object]
                && package.object("policy")["version"] is Int, "企业配置不兼容")
        let pinned = try manifest()
        try requireClient(spec.list("assets").count == pinned.count)
        for asset in pinned {
            try requireClient(
                spec.list("assets").contains {
                    $0.text("name") == asset.text("name") && $0.text("sha256") == asset.text("sha256")
                }, "企业绘制资源版本不一致")
        }
        for template in package.list("templates") {
            let data = Data(template.text("documentJson").utf8)
            let doc = try Object.parse(data)
            try requireClient(
                data.digest == template.text("documentSha256") && doc.text("engineVersion") == engine
                    && doc["fields"] is [Object], "水印模板校验失败")
        }
    }
}

struct EnterpriseVault {
    private let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "cn.kindyear.kwatermarkcam.enterprise" + EnterpriseProtocol.namespace,
        kSecAttrAccount as String: "session",
    ]
    func read() throws -> Object {
        var result: CFTypeRef?
        let status = SecItemCopyMatching(
            query.merging([kSecReturnData as String: true]) { $1 } as CFDictionary, &result)
        if status == errSecItemNotFound { return [:] }
        guard status == errSecSuccess, let data = result as? Data else {
            throw ClientError("无法读取企业凭据，请先解锁设备")
        }
        return try Object.parse(data)
    }
    func save(_ state: Object) throws {
        let fields: [String: Any] = [
            kSecValueData as String: try state.encoded(),
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
        ]
        var status = SecItemUpdate(query as CFDictionary, fields as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(query.merging(fields) { $1 } as CFDictionary, nil)
        }
        try requireClient(status == errSecSuccess, "企业凭据保存失败")
    }
}

private final class RejectRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
    ) { completionHandler(nil) }
}

class EnterpriseTransport {
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false
        config.urlCache = nil
        return URLSession(configuration: config, delegate: RejectRedirects(), delegateQueue: nil)
    }()
    deinit { session.invalidateAndCancel() }

    func destination(for url: URL) throws -> URL { url }

    func download(_ request: URLRequest) async throws -> (URL, URLResponse) {
        try await session.download(for: request)
    }

    func send(
        _ server: String, _ path: String, auth: String? = nil, body: Data? = nil,
        type: String = "application/json", limit: Int = 16 * 1024 * 1024
    ) async throws -> (Data, Int?) {
        guard path.hasPrefix("/api/"), let url = URL(string: try EnterpriseProtocol.endpoint(server) + path)
        else { throw ClientError("地址无效") }
        var r = URLRequest(
            url: try destination(for: url), cachePolicy: .reloadIgnoringLocalCacheData,
            timeoutInterval: path == "/api/client/config" ? 4 : 60)
        if let auth { r.setValue(auth, forHTTPHeaderField: "Authorization") }
        if let body {
            r.httpMethod = "POST"
            r.httpBody = body
            r.setValue(type, forHTTPHeaderField: "Content-Type")
        }
        let (file, response) = try await download(r)
        defer { try? FileManager.default.removeItem(at: file) }
        guard let http = response as? HTTPURLResponse,
            let size = try file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= limit
        else { throw ClientError("响应过大") }
        let data = try Data(contentsOf: file)
        guard (200..<300).contains(http.statusCode) else {
            throw ClientError(
                (try? Object.parse(data).required("error")) ?? "请求失败（\(http.statusCode)）", http.statusCode)
        }
        return (data, http.value(forHTTPHeaderField: "X-KWC-Config-Version").flatMap(Int.init))
    }
}
