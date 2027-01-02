import Foundation
import UIKit

struct EnterpriseReceipt: Codable, Identifiable {
    let id: String
    let owner: String
    let capturedAt: String
    let deadline: String
    let digest: String
    let location: String
    let hidden: Bool
    let width: Int
    let height: Int
    var grant: String
    var status = "pending"
    var issue = ""
    var jpeg: Data
    var confirmedID: String?
    var confirmedDigest: String?
    var syncAcknowledged: Bool?
    var hasReceipt: Bool { syncAcknowledged == true && confirmedID == id && confirmedDigest == digest }

    mutating func confirm(_ response: Object) throws {
        try requireClient(acknowledged(response) && !jpeg.isEmpty && jpeg.digest == digest, "回执或原片摘要不匹配")
        confirmedID = id
        confirmedDigest = digest
        syncAcknowledged = true
        status = "synced"
        grant = ""
    }

    func acknowledged(_ result: Object) -> Bool {
        result["syncAcknowledged"] as? Bool == true && result.text("id") == id
            && result.text("sha256") == digest
    }
    func multipart(_ boundary: String) throws -> Data {
        try requireClient(!jpeg.isEmpty && jpeg.digest == digest, "本地原片校验未通过")
        var data = Data()
        func field(_ key: String, _ value: String) {
            data.append(
                Data(
                    "--\(boundary)\r\nContent-Disposition: form-data; name=\"\(key)\"\r\n\r\n\(value)\r\n"
                        .utf8))
        }
        field("sha256", digest)
        field("capturedAt", capturedAt)
        field("location", location)
        if hidden {
            field("hiddenWatermarkVersion", "1")
            field("imageWidth", String(width))
            field("imageHeight", String(height))
        }
        data.append(
            Data(
                "--\(boundary)\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"
                    .utf8))
        data.append(jpeg)
        data.append(Data("\r\n--\(boundary)--\r\n".utf8))
        return data
    }
}

struct EnterpriseQueue {
    var root = EnterpriseProtocol.root.appending(path: "queue")
    func write(_ item: EnterpriseReceipt) throws {
        try EnterpriseProtocol.check(item.id)
        try EnterpriseProtocol.create(root)
        let destination = root.appending(path: item.id + ".plist")
        // Commit the immutable original first. A failed journal update can safely be retried.
        if !FileManager.default.fileExists(atPath: destination.path) {
            try requireClient(!item.jpeg.isEmpty && item.jpeg.digest == item.digest, "原片缺失")
            let initial = PropertyListEncoder()
            initial.outputFormat = .binary
            try initial.encode(item).write(to: destination, options: [.atomic, .completeFileProtection])
            return
        }
        let original = root.appending(path: item.id + ".jpg")
        var metadata = item
        if !item.jpeg.isEmpty {
            try requireClient(item.jpeg.digest == item.digest, "私有原片摘要不匹配")
            if FileManager.default.fileExists(atPath: original.path) {
                try requireClient(
                    try Data(contentsOf: original, options: .mappedIfSafe).digest == item.digest, "已有原片不一致")
            } else {
                try item.jpeg.write(to: original, options: [.atomic, .completeFileProtection])
            }
            metadata.jpeg = Data()
        }
        let encoder = PropertyListEncoder()
        encoder.outputFormat = .binary
        try encoder.encode(metadata).write(to: destination, options: [.atomic, .completeFileProtection])
    }
    func release(code: String, owner: String, album: Data) throws {
        try EnterpriseProtocol.check(code)
        let file = root.appending(path: code + ".plist")
        let record = try read(file, includeImage: false)
        try requireClient(
            record.owner == owner && record.status == "synced" && record.hasReceipt && record.jpeg.isEmpty
                && album.digest == record.digest, "相册副本或上传回执不匹配")
        let local = root.appending(path: code + ".jpg")
        try requireClient(
            try Data(contentsOf: local, options: .mappedIfSafe).digest == record.digest, "私有原片校验失败")
        try FileManager.default.removeItem(at: local)
    }
    func files() throws -> [URL] {
        try EnterpriseProtocol.create(root)
        return try FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil).filter {
            $0.pathExtension == "plist"
        }
    }
    func read(_ file: URL, includeImage: Bool = true) throws -> EnterpriseReceipt {
        var item = try PropertyListDecoder().decode(
            EnterpriseReceipt.self, from: Data(contentsOf: file, options: .mappedIfSafe))
        try requireClient(file.lastPathComponent == item.id + ".plist", "企业队列记录异常")
        try EnterpriseProtocol.check(item.id)
        if includeImage && item.jpeg.isEmpty {
            let url = root.appending(path: item.id + ".jpg")
            item.jpeg = try Data(contentsOf: url, options: .mappedIfSafe)
        }
        if includeImage { try requireClient(item.jpeg.digest == item.digest, "本地原片异常") }
        return item
    }
    func summary(owner: String) throws -> [EnterpriseReceipt] {
        try files().compactMap { file in
            var item = try read(file, includeImage: false)
            guard item.owner == owner else { return nil }
            item.jpeg = Data()
            item.grant = ""
            return item
        }.sorted { $0.capturedAt < $1.capturedAt }
    }
}

struct CorporateShot {
    let ticket: Object
    let owner: String
    let context: Object
    let location: Object
    let date: Date
    let document: Object
    let allowDelete: Bool

    func process(_ image: UIImage) throws -> (UIImage, Data) {
        let overlay = try EnterpriseRenderer.shared.overlay(
            document: document, context: context, size: image.size)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let stamped = UIGraphicsImageRenderer(size: image.size, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: image.size))
            overlay.draw(at: .zero)
        }
        let code = try ticket.required("id")
        var payload: String?
        if let hidden = ticket["hiddenWatermark"] as? Object {
            try requireClient(
                hidden.number("version") == 1 && hidden.text("algorithm") == "kwc-dwtdct-qim-v1"
                    && hidden.text("payload").hasPrefix(String(code.dropFirst(4)).lowercased()), "隐藏水印协议错误")
            payload = try hidden.required("payload")
        }
        let data = try EnterpriseRenderer.jpeg(stamped, payload: payload)
        let record = EnterpriseReceipt(
            id: code, owner: owner, capturedAt: EnterpriseProtocol.iso(date),
            deadline: try ticket.required("syncBefore"), digest: data.digest,
            location: String(decoding: try location.encoded(), as: UTF8.self), hidden: payload != nil,
            width: Int(image.size.width), height: Int(image.size.height), grant: ticket.text("uploadGrant"),
            jpeg: data)
        try EnterpriseQueue().write(record)
        return (stamped, data)
    }
}
