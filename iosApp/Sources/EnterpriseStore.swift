import CoreLocation
import Darwin
import SwiftUI
import WatermarkShared

// A calibrated clock must not follow manual wall clock changes. Never reuse an anchor after reboot.
struct LeaseClock {
    static func boot() -> String {
        var t = timeval()
        var size = MemoryLayout<timeval>.size
        guard sysctlbyname("kern.boottime", &t, &size, nil, 0) == 0 else { return "" }
        return "\(t.tv_sec)-\(t.tv_usec)"
    }
    static func elapsed() -> Double {
        var ts = timespec()
        clock_gettime(CLOCK_MONOTONIC_RAW, &ts)
        return Double(ts.tv_sec) + Double(ts.tv_nsec) / 1e9
    }
    static func now(_ state: Object) throws -> Date {
        let diff = elapsed() - state.number("elapsed")
        try requireClient(
            !state.text("boot").isEmpty && state.text("boot") == boot() && diff >= 0, "请联网校准企业时间")
        return try EnterpriseProtocol.date(state.text("time")).addingTimeInterval(diff)
    }
}

@MainActor
final class EnterpriseStore: ObservableObject {
    private let vault = EnterpriseVault()
    private let transport: EnterpriseTransport
    private let queue = EnterpriseQueue()
    @Published private(set) var state = Object()
    @Published private(set) var config = Object() { didSet { catalog = .make(config) } }
    private(set) var catalog = EnterpriseTemplateCatalog.make([:])
    @Published private(set) var busy = false
    @Published private(set) var records = [EnterpriseReceipt]()
    @Published var message = ""
    @Published var notice = ""
    @Published private(set) var remaining = 0
    private var storageFailure = false
    private var needsUnlock = false
    func recoverAfterUnlock() {
        guard needsUnlock, UIApplication.shared.isProtectedDataAvailable else { return }
        needsUnlock = false
        loadBinding()
    }
    private var packageFile: URL { EnterpriseProtocol.root.appending(path: "package.json") }
    var server: String { state.text("server") }
    var bound: Bool { !state.text("device").isEmpty }
    var enabled: Bool { bound && state["enabled"] as? Bool == true }
    var blocked: Bool { storageFailure || state["blocked"] as? Bool == true }
    var owner: String {
        Data([server, state.text("device"), state.text("user")].joined(separator: "|").utf8).digest
    }
    var policy: Object { config.object("policy") }
    var projects: [Object] { config.list("projects") }
    var projectID: String {
        policy.text("projectMode") == "forced" ? policy.text("forcedProject") : state.text("project")
    }
    var templateID: String { state.text("template") }
    var template: Object { templates.first { $0.text("id") == templateID } ?? [:] }
    var document: Object { (try? Object.parse(Data(template.text("documentJson").utf8))) ?? [:] }
    var editable: [Object] {
        document.list("fields").filter {
            $0["locked"] as? Bool != true && ["", "value"].contains($0.text("source"))
                && !["TIME", "DATE", "DATE_TIME", "COORDINATES"].contains($0.text("type"))
        }
    }
    var fields: Object {
        let keys = Set(editable.map { $0.text("id") })
        return state.object("values:" + templateID).filter { keys.contains($0.key) }
    }
    var pending: [EnterpriseReceipt] { records.filter { $0.status != "synced" } }
    var versions: Object { state["restriction"] as? Object ?? policy.object("clientVersions") }
    var versionAction: String? {
        guard !versions.isEmpty else { return nil }
        if EnterpriseProtocol.version < Int(versions.number("min")) { return "升级" }
        if EnterpriseProtocol.version > Int(versions.number("max")) { return "降级" }
        return nil
    }
    var visible: [EnterpriseTemplateEntry] {
        guard projects.contains(where: { $0.text("id") == projectID }) else { return [] }
        return catalog.forProject(projectId: projectID)
    }
    var templates: [Object] {
        let ids = Set(visible.map(\.id))
        return config.list("templates").filter { ids.contains($0.text("id")) }
    }
    init(transport: EnterpriseTransport = EnterpriseTransport()) {
        self.transport = transport
        loadBinding()
    }
    private func loadBinding() {
        if !UIApplication.shared.isProtectedDataAvailable {
            needsUnlock = true
            return
        }
        do {
            try EnterpriseProtocol.create(EnterpriseProtocol.root)
            state = try vault.read()
            if bound {
                try inventory()
                let cached = try Object.parse(Data(contentsOf: packageFile))
                try EnterpriseProtocol.validate(cached, user: state.text("user"))
                try requireClient(cached.object("policy").number("version") == state.number("version"))
                config = cached
                catalog = .make(cached)
                remaining = (try? validTickets().count) ?? 0
            }
        } catch {
            storageFailure = true
            message = error.localizedDescription
        }
    }
    func inventory() throws { records = try queue.summary(owner: owner) }
    private func persist() throws {
        do { try vault.save(state) } catch {
            storageFailure = true
            throw error
        }
    }
    private func invalidate() throws {
        state["blocked"] = true
        remaining = 0
        try persist()
    }
    private func calibrate(_ data: Object) throws {
        _ = try EnterpriseProtocol.date(data.text("serverTime"))
        state["time"] = data.text("serverTime")
        state["elapsed"] = LeaseClock.elapsed()
        state["boot"] = LeaseClock.boot()
    }
    func select(project: String? = nil, template: String? = nil, values: Object? = nil) throws {
        if let project { state["project"] = project }
        if !projects.contains(where: { $0.text("id") == projectID }) {
            state["project"] = projects.first?.text("id") ?? ""
        }
        if let template { state["template"] = template }
        if !templates.contains(where: { $0.text("id") == templateID }) {
            state["template"] = templates.first?.text("id") ?? ""
        }
        if let values { state["values:" + templateID] = values }
        try persist()
        remaining = (try? validTickets().count) ?? 0
    }
    func setEnabled(_ value: Bool, authorized: Bool) throws {
        if value { try requireClient(bound && !blocked && authorized, "请授予定位权限并同步企业配置") }
        state["enabled"] = value
        remaining = (try? validTickets().count) ?? 0
        try persist()
    }
    func perform(_ action: () async throws -> Void) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do { try await action() } catch { message = error.localizedDescription }
    }
    func activate(_ input: String, username: String, password: String, ticket: String?, authorized: Bool)
        async throws
    {
        try requireClient(authorized, "请先在系统中授予使用期间定位权限")
        let server = try EnterpriseProtocol.endpoint(input)
        let old = try vault.read()
        try requireClient(
            old.text("device").isEmpty
                || (ticket == nil && server == old.text("server") && username == old.text("username")),
            "请先完成同步并解绑原企业")
        let installation = old.text("installation").isEmpty ? UUID().uuidString : old.text("installation")
        var body: Object = ["installationId": installation, "deviceName": "iPhone · iOS"]
        if let ticket {
            body["ticket"] = ticket
        } else {
            body["username"] = username
            body["password"] = password
        }
        let (bytes, _) = try await transport.send(
            server, ticket == nil ? "/api/activate" : "/api/bindings/consume", body: body.encoded())
        let auth = try Object.parse(bytes)
        let device = try auth.required("deviceId")
        let user = try auth.object("config").object("user").required("id")
        try requireClient(!bound || (device == state.text("device") && user == state.text("user")), "设备身份不匹配")
        if !bound {
            state = [
                "installation": installation, "server": server,
                "username": auth.text("username").isEmpty ? username : auth.text("username"),
                "device": device, "user": user,
            ]
        }
        state["access"] = try auth.required("accessToken")
        state["refresh"] = try auth.required("refreshToken")
        try invalidate()
        try await refresh(full: true)
        try setEnabled(true, authorized: authorized)
        notice = "已绑定 " + config.object("organization").text("name")
        try await reserve()
        try inventory()
        try? await reportHealth()
    }
    func unbind() async throws {
        try inventory()
        try requireClient(pending.isEmpty, "还有未同步照片，完成补传后才能解绑")
        _ = try await api("/api/client/unbind", [:])
        try vault.save(["installation": state.text("installation")])
        state = [:]
        config = [:]
        records = []
        remaining = 0
        try? FileManager.default.removeItem(at: packageFile)
        try? FileManager.default.removeItem(at: EnterpriseProtocol.root.appending(path: "tickets"))
        notice = "已解绑，历史照片保留"
    }
    private func request(
        _ path: String, body: Data?, type: String, grant: String? = nil, expectedVersion: Int? = nil
    ) async throws -> Data {
        func execute() async throws -> Data {
            let token = grant.map { "Upload " + $0 } ?? ("Bearer " + state.text("access"))
            let (bytes, version) = try await transport.send(
                server, path, auth: token, body: body, type: type, limit: 24 * 1024 * 1024)
            if let version {
                if version != Int(state.number("version")) { try invalidate() }
                if let expectedVersion {
                    try requireClient(version == expectedVersion, "下载期间企业配置已更新，请重新同步")
                }
            }
            return bytes
        }
        do {
            do { return try await execute() } catch let e as ClientError where e.status == 401 && grant == nil
            {
                let (bytes, _) = try await transport.send(
                    server, "/api/client/refresh", body: ["refreshToken": state.text("refresh")].encoded())
                let session = try Object.parse(bytes)
                try requireClient(
                    session.text("deviceId") == state.text("device")
                        && session.object("config").object("user").text("id") == state.text("user"))
                let access = try session.required("accessToken")
                let refresh = try session.required("refreshToken")
                state["access"] = access
                state["refresh"] = refresh
                try persist()
                return try await execute()
            }
        } catch let e as ClientError {
            if [401, 403].contains(e.status) || (grant == nil && e.status == 409) { try invalidate() }
            throw e
        }
    }
    private func api(_ path: String, _ body: Object? = nil, grant: String? = nil) async throws -> Object {
        try await Object.parse(request(path, body: body?.encoded(), type: "application/json", grant: grant))
    }
    func refreshDeletionPolicy() async throws {
        try requireClient(bound && !busy, "请等待同步完成")
        busy = true
        defer { busy = false }
        try await refresh()
        try inventory()
    }
    private func refresh(full: Bool = false) async throws {
        if !full {
            let data = try await api("/api/client/config")
            let p = data.object("policy")
            if !blocked && !config.isEmpty && p.number("version") == policy.number("version")
                && NSDictionary(dictionary: p).isEqual(to: policy)
                && NSDictionary(dictionary: data.object("user")).isEqual(to: config.object("user"))
                && NSDictionary(dictionary: data.object("capabilities")).isEqual(
                    to: config.object("capabilities"))
            {
                try calibrate(data)
                try persist()
                return
            }
            state["restriction"] = p["clientVersions"]
        }
        try invalidate()
        let package = try await api("/api/client/watermark-package")
        try EnterpriseProtocol.validate(package, user: state.text("user"))
        try EnterpriseProtocol.create(EnterpriseProtocol.assets)
        for entry in try EnterpriseProtocol.manifest() {
            let name = entry.text("name")
            let target = EnterpriseProtocol.assets.appending(path: name)
            if (try? Data(contentsOf: target, options: .mappedIfSafe).digest) == entry.text("sha256") {
                continue
            }
            let bytes = try await request(
                "/api/client/watermark-assets/" + name, body: nil, type: "application/octet-stream",
                expectedVersion: Int(package.object("policy").number("version")))
            try requireClient(bytes.digest == entry.text("sha256"), "绘制资源摘要不匹配")
            try bytes.write(to: target, options: [.atomic, .completeFileProtection])
        }
        let current = try await api("/api/client/config")
        try requireClient(
            current.object("policy").number("version") == package.object("policy").number("version")
                && current.object("user").text("id") == state.text("user"), "企业配置已变更，请重新同步")
        try package.save(packageFile)
        config = package
        state["version"] = policy["version"]
        state["restriction"] = nil
        try calibrate(package)
        state["blocked"] = false
        storageFailure = false
        try select()
    }
    private var ticketFolder: URL { EnterpriseProtocol.root.appending(path: "tickets") }
    private func ticketFile() throws -> URL {
        let key: Object = [
            "owner": owner, "version": policy.number("version"), "project": projectID, "template": templateID,
            "digest": template.text("documentSha256"), "values": fields,
        ]
        return try ticketFolder.appending(path: key.encoded().digest + ".json")
    }
    private func allocation() throws -> Object {
        let file = try ticketFile()
        if !FileManager.default.fileExists(atPath: file.path) { return [:] }
        return try Object.parse(Data(contentsOf: file))
    }
    private func validTickets() throws -> [Object] {
        guard enabled, !blocked, versionAction == nil else { return [] }
        let now = try LeaseClock.now(state)
        for key in ["organization", "user"] {
            let expiry = config.object(key).text("expiresAt")
            if !expiry.isEmpty, try EnterpriseProtocol.date(expiry) <= now { return [] }
        }
        return try allocation().list("captures").filter { t in
            guard let issued = try? EnterpriseProtocol.date(t.text("issuedAt")), issued <= now,
                let expiry = try? EnterpriseProtocol.date(t.text("captureBefore"))
            else { return false }
            return expiry > now && t.text("deviceId") == state.text("device")
                && t.text("userId") == state.text("user") && t.text("projectId") == projectID
                && t.text("templateId") == templateID
                && t.object("snapshot").number("policyVersion") == policy.number("version")
                && t.object("snapshot").object("template").text("documentSha256")
                    == template.text("documentSha256")
        }
    }
    private func reserve() async throws {
        guard enabled, !blocked, versionAction == nil, !template.isEmpty else { return }
        let count = min(50, max(1, Int(policy.number("reserveCount"))))
        let valid = try validTickets()
        remaining = valid.count
        guard valid.count < min(count, 3) else { return }
        let old = try allocation().text("requestId")
        let rid = old.isEmpty ? UUID().uuidString : old
        let file = try ticketFile()
        try EnterpriseProtocol.create(ticketFolder)
        try (["captures": valid, "requestId": rid] as Object).save(file)
        let response = try await api(
            "/api/captures/reserve",
            [
                "projectId": projectID, "templateId": templateID, "requestId": rid,
                "versionCode": EnterpriseProtocol.version, "fields": fields, "count": count,
                "capabilities": ["logoVersion": 1, "hiddenWatermarkVersion": 1, "uploadGrantVersion": 1],
            ])
        try requireClient(!blocked && response.list("captures").count == count, "配置已变化，请重新同步")
        let tickets = valid + response.list("captures")
        try requireClient(Set(tickets.map { $0.text("id") }).count == tickets.count)
        try (["captures": tickets] as Object).save(file)
        try calibrate(response)
        try persist()
        remaining = try validTickets().count
    }
    func prepare(location: CLLocation?, precise: Bool) async throws -> CorporateShot {
        try requireClient(enabled && !busy, "企业服务正在同步")
        busy = true
        defer { busy = false }
        let previous = try ticketFile()
        do {
            try await refresh()
            try requireClient(previous == (try ticketFile()), "企业配置已更新，请确认新水印后重新拍摄")
            try await reserve()
        } catch let error as URLError
            where [
                .notConnectedToInternet, .networkConnectionLost, .cannotConnectToHost, .cannotFindHost,
                .timedOut, .dnsLookupFailed,
            ].contains(error.code)
        {
            try requireClient(policy["offlineCapture"] as? Bool == true, "当前企业要求联网拍摄")
            notice = "正在使用有效离线授权"
        }
        try requireClient(
            enabled && !blocked && !template.isEmpty && versionAction == nil, "企业授权不可用，请重新同步或检查客户端版本")
        let date = try LeaseClock.now(state)
        guard let location, abs(location.timestamp.timeIntervalSinceNow) < 120,
            location.horizontalAccuracy >= 0
        else { throw ClientError("请等待获取实时位置") }
        guard let project = projects.first(where: { $0.text("id") == projectID }) else {
            throw ClientError("项目已变更")
        }
        try EnterpriseProtocol.fence(project.object("geofence"), location: location, precise: precise)
        let tickets = try validTickets()
        guard let ticket = tickets.first else { throw ClientError("无有效离线编号，请联网同步") }
        let snapshot = ticket.object("snapshot")
        try EnterpriseProtocol.fence(snapshot.object("geofence"), location: location, precise: precise)
        let code = try ticket.required("id")
        try EnterpriseProtocol.check(code)
        let lat = location.coordinate.latitude
        let lng = location.coordinate.longitude
        let position: Object = [
            "latitude": lat, "longitude": lng, "accuracy": location.horizontalAccuracy,
            "coordinateSystem": "WGS84", "mocked": location.sourceInformation?.isSimulatedBySoftware ?? false,
            "measuredAt": EnterpriseProtocol.iso(
                date.addingTimeInterval(location.timestamp.timeIntervalSinceNow)),
        ]
        let context: Object = [
            "timestamp": Int64(date.timeIntervalSince1970 * 1000), "timeZone": TimeZone.current.identifier,
            "projectName": snapshot.text("projectName"), "photographer": snapshot.text("userName"),
            "fields": snapshot.object("fields"), "code": code, "latitude": lat, "longitude": lng,
            "locationDisplay": "COORDINATES",
        ]
        var batch = try allocation()
        batch["captures"] = Array(tickets.dropFirst())
        try batch.save(ticketFile())
        remaining = tickets.count - 1
        return CorporateShot(
            ticket: ticket, owner: owner, context: context, location: position, date: date,
            document: document, allowDelete: policy["canDeleteOwn"] as? Bool == true
        )
    }
    private func upload(_ item: EnterpriseReceipt) async throws -> Object {
        try requireClient(item.owner == owner)
        try EnterpriseProtocol.check(item.id)
        let grant = item.grant.isEmpty ? nil : item.grant
        guard grant != nil || !blocked else { throw ClientError("账号待恢复") }
        let route = "/api/captures/" + item.id
        if grant != nil || (try? EnterpriseProtocol.date(item.deadline)) ?? .distantPast <= Date() {
            let review = try await api(
                route + "/recovery", ["sha256": item.digest, "capturedAt": item.capturedAt], grant: grant)
            switch review.text("status") {
            case "pending": return ["status": "review"]
            case "rejected": return ["status": "blocked"]
            case "synced":
                try requireClient(item.acknowledged(review), "补传回执不匹配")
                return review
            case "approved", "ready": break
            default: throw ClientError("无法确认补传状态")
            }
        }
        let boundary = UUID().uuidString
        let body = try await Task.detached { try item.multipart(boundary) }.value
        let bytes = try await request(
            route + "/upload", body: body, type: "multipart/form-data; boundary=" + boundary, grant: grant)
        return try Object.parse(bytes)
    }
    func releaseCopies() async throws {
        try requireClient(bound && !blocked, "请先恢复企业授权")
        let source = PhotoJournal.forOwner(owner)
        var released = 0
        for url in try source.files() {
            guard let item = try? source.read(url), let code = item.code,
                records.contains(where: { $0.id == code && $0.hasReceipt }),
                FileManager.default.fileExists(atPath: queue.root.appending(path: code + ".jpg").path)
            else { continue }
            let bytes = try await Album.data(item)
            try queue.release(code: code, owner: owner, album: bytes)
            released += 1
        }
        notice = "已核验并释放 " + String(released) + " 张私有副本"
    }
    private func reportHealth() async throws {
        if !blocked && config.object("capabilities").number("syncReportVersion") == 1 {
            let items = pending
            let free =
                (try? EnterpriseProtocol.root.resourceValues(forKeys: [.volumeAvailableCapacityKey])
                    .volumeAvailableCapacity) ?? 0
            let report: Object = [
                "pending": items.count, "blocked": items.filter { $0.status == "blocked" }.count,
                "reviewing": items.filter { $0.status == "review" }.count,
                "failed": items.filter { $0.status == "failed" }.count,
                "oldest": items.first?.capturedAt as Any? ?? NSNull(),
                "deadline": items.map { $0.deadline }.min() as Any? ?? NSNull(),
                "clientVersion": "iOS "
                    + (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "dev"),
                "versionCode": EnterpriseProtocol.version, "configVersion": policy.number("version"),
                "freeBytes": free,
            ]
            _ = try await api("/api/client/sync-report", report)
        }
    }

    func sync() async {
        guard bound, !busy else { return }
        busy = true
        defer { busy = false }
        var failure: String?
        do {
            try await refresh()
            try await reserve()
        } catch { failure = error.localizedDescription }
        do {
            for file in try queue.files() {
                try Task.checkCancellation()
                var item = try queue.read(file, includeImage: false)
                guard item.owner == owner, item.status != "synced", item.status != "blocked" else { continue }
                do {
                    item = try queue.read(file)
                    let response = try await upload(item)
                    item.issue = ""
                    switch response.text("status") {
                    case "review", "blocked": item.status = response.text("status")
                    default: try item.confirm(response)
                    }
                } catch {
                    item.status = "failed"
                    item.issue = error.localizedDescription
                    failure = item.issue
                    if error is URLError {
                        try queue.write(item)
                        break
                    }
                }
                try queue.write(item)
            }
            try inventory()
            if blocked && failure == nil { try await refresh(full: true) }
            try await reportHealth()
        } catch { failure = error.localizedDescription }
        notice = failure ?? (pending.isEmpty ? "同步完成" : "仍有 \(pending.count) 张待处理")
    }
}
