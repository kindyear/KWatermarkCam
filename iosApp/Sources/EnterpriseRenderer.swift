import JavaScriptCore
import UIKit
import WatermarkShared

// Only bundled digest-pinned SDK code is evaluated. Template and context are JS arguments.
final class EnterpriseRenderer {
    static let shared = EnterpriseRenderer()
    private let lock = NSLock()
    private var engine: JSValue?
    private func load(_ directory: URL) throws -> JSValue {
        if let engine { return engine }
        guard let js = JSContext() else { throw ClientError("无法启动企业绘制引擎") }
        let assets = try EnterpriseProtocol.manifest()
        func bytes(_ name: String) throws -> Data {
            let data = try Data(contentsOf: directory.appending(path: name), options: .mappedIfSafe)
            try requireClient(
                assets.contains { $0.text("name") == name && $0.text("sha256") == data.digest }, "绘制资源校验失败")
            return data
        }
        func array(_ name: String) throws -> JSValue {
            let data = try bytes(name) as NSData
            guard
                let object = JSObjectMakeTypedArray(
                    js.jsGlobalContextRef, kJSTypedArrayTypeUint8Array, data.length, nil),
                let pointer = JSObjectGetTypedArrayBytesPtr(js.jsGlobalContextRef, object, nil)
            else { throw ClientError("字体载入失败") }
            memcpy(pointer, data.bytes, data.length)
            return JSValue(jsValueRef: object, in: js)
        }
        js.evaluateScript(
            """
            class TextEncoder { encode(s){return Uint8Array.from(unescape(encodeURIComponent(s)),c=>c.charCodeAt(0))} }
            class TextDecoder {
             constructor(label="utf-8"){this.label=label.toLowerCase()}
             decode(bytes){
             let s="";
             for(let i=0;i<bytes.length;i+=8192)s+=String.fromCharCode(...bytes.subarray(i,i+8192));
             if(this.label==="utf-8"||this.label==="utf8")return decodeURIComponent(escape(s));
             if(this.label==="utf-16be"||this.label==="utf-16le"){
             let t="",b=this.label==="utf-16be"?0:1;
             for(let i=0;i<s.length;i+=2)t+=String.fromCharCode(s.charCodeAt(i+b)*256+s.charCodeAt(i+1-b));
             return t}
             return s}
            }
            """)
        js.evaluateScript(String(decoding: try bytes("engine.js"), as: UTF8.self))
        guard let sdk = js.objectForKeyedSubscript("KWCEngine"),
            try sdk.invokeMethod(
                "loadFonts",
                withArguments: [array("NotoSansCJKsc-Regular.otf"), array("NotoSansCJKsc-Bold.otf")])?
                .toString() == EnterpriseProtocol.engine
        else { throw ClientError("企业绘制引擎不兼容") }
        engine = sdk
        return sdk
    }
    private func glyph(_ d: String) throws -> CGPath {
        let scanner = Scanner(string: d)
        scanner.locale = Locale(identifier: "en_US_POSIX")
        let path = CGMutablePath()
        func point() throws -> CGPoint {
            guard let x = scanner.scanDouble(), let y = scanner.scanDouble(), x.isFinite, y.isFinite else {
                throw ClientError("字形坐标无效")
            }
            return CGPoint(x: x, y: y)
        }
        while !scanner.isAtEnd {
            switch scanner.scanCharacter() {
            case "M": path.move(to: try point())
            case "L": path.addLine(to: try point())
            case "C":
                let a = try point()
                let b = try point()
                path.addCurve(to: try point(), control1: a, control2: b)
            case "Q":
                let a = try point()
                path.addQuadCurve(to: try point(), control: a)
            case "Z": path.closeSubpath()
            default: throw ClientError("字形指令无效")
            }
        }
        return path
    }

    func overlay(document: Object, context: Object, size: CGSize, directory: URL = EnterpriseProtocol.assets)
        throws -> UIImage
    {
        lock.lock()
        defer { lock.unlock() }
        let sdk = try load(directory)
        guard
            let scene = sdk.invokeMethod(
                "compile", withArguments: [document, context, Int(size.width), Int(size.height)])?
                .toDictionary() as? Object,
            scene.text("engineVersion") == EnterpriseProtocol.engine, let items = scene["items"] as? [Object],
            !items.isEmpty, items.count <= 5000,
            scene.list("lines").contains(where: { $0.text("text").contains(context.text("code")) })
        else { throw ClientError("无法绘制完整防伪编号，请检查企业模板") }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        var failure: Error?
        let image = UIGraphicsImageRenderer(size: size, format: format).image { renderer in
            let c = renderer.cgContext
            do {
                var cache = [String: CGPath]()
                for item in items {
                    c.saveGState()
                    defer { c.restoreGState() }
                    guard let color = UInt32(item.text("fill").dropFirst(), radix: 16),
                        item.text("fill").count == 9
                    else { throw ClientError("颜色无效") }
                    func channel(_ shift: Int) -> CGFloat { CGFloat((color >> shift) & 255) / 255 }
                    c.setFillColor(red: channel(24), green: channel(16), blue: channel(8), alpha: channel(0))
                    let x = item.number("x")
                    let y = item.number("y")
                    let r = item.number("radius")
                    if item["shadow"] as? Bool == true {
                        let s = min(size.width, size.height) / 1080
                        c.setShadow(
                            offset: CGSize(width: 0, height: 2 * s), blur: 4 * s,
                            color: UIColor.black.withAlphaComponent(0.82).cgColor)
                    }
                    switch item.text("kind") {
                    case "rect":
                        c.addPath(
                            UIBezierPath(
                                roundedRect: CGRect(
                                    x: x, y: y, width: item.number("width"), height: item.number("height")),
                                cornerRadius: r
                            ).cgPath)
                    case "circle": c.addEllipse(in: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r))
                    case "path":
                        c.translateBy(x: x, y: y)
                        c.scaleBy(x: item.number("sx"), y: item.number("sy"))
                        let d = try item.required("d")
                        let path = try cache[d] ?? glyph(d)
                        cache[d] = path
                        c.addPath(path)
                    default: throw ClientError("绘制协议无效")
                    }
                    c.fillPath()
                }
                if let logo = document["logo"] as? Object {
                    let uri = logo.text("dataUrl")
                    let prefix = "data:image/png;base64,"
                    guard uri.hasPrefix(prefix), uri.count <= 46000,
                        let data = Data(base64Encoded: String(uri.dropFirst(prefix.count))),
                        data.starts(with: [137, 80, 78, 71, 13, 10, 26, 10]),
                        let logoImage = UIImage(data: data),
                        logoImage.size.width == logo.number("pixelWidth"),
                        logoImage.size.height == logo.number("pixelHeight"),
                        max(logoImage.size.width, logoImage.size.height) <= 256,
                        (0.03...0.5).contains(logo.number("widthFraction")),
                        (0.05...1).contains(logo.number("opacity")),
                        (0...1).contains(logo.number("x")), (0...1).contains(logo.number("y"))
                    else { throw ClientError("企业 Logo 无效") }
                    let aspect = logoImage.size.width / logoImage.size.height
                    let w = min(size.width * logo.number("widthFraction"), size.height * 0.5 * aspect)
                    let h = w / aspect
                    logoImage.draw(
                        in: CGRect(
                            x: (size.width - w) * logo.number("x"), y: (size.height - h) * logo.number("y"),
                            width: w, height: h), blendMode: .normal, alpha: logo.number("opacity"))
                }
            } catch { failure = error }
        }
        if let failure { throw failure }
        return image
    }

    static func pixels(_ image: UIImage) throws -> (NSMutableData, CGContext) {
        let w = Int(image.size.width)
        let h = Int(image.size.height)
        guard let data = NSMutableData(length: w * h * 4), let space = CGColorSpace(name: CGColorSpace.sRGB),
            let c = CGContext(
                data: data.mutableBytes, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                space: space,
                bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.noneSkipFirst.rawValue)
        else { throw ClientError("图像缓冲区不足") }
        c.translateBy(x: 0, y: CGFloat(h))
        c.scaleBy(x: 1, y: -1)
        UIGraphicsPushContext(c)
        image.draw(in: CGRect(origin: .zero, size: image.size))
        UIGraphicsPopContext()
        return (data, c)
    }
    static func jpeg(_ image: UIImage, payload: String?) throws -> Data {
        var output = image
        if let payload {
            let (bytes, c) = try pixels(image)
            guard
                EnterpriseBridge.shared.watermark(
                    data: bytes, width: Int32(c.width), height: Int32(c.height), payload: payload) == payload,
                let result = c.makeImage()
            else { throw ClientError("隐藏水印写入失败") }
            output = UIImage(cgImage: result)
        }
        guard let data = output.jpegData(compressionQuality: 0.96) else { throw ClientError("照片编码失败") }
        return data
    }
}
