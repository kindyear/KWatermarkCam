import UIKit
import WatermarkShared

struct Stamp {
    let text: String
    let layout: WatermarkLayoutSpec
    let title: String
    var lines: [String]? = nil
}

enum PhotoStamp {
    private static func render(size: CGSize, source: UIImage?, stamp: Stamp, sample: Bool = false) -> UIImage
    {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = source != nil
        return UIGraphicsImageRenderer(size: size, format: format).image { renderer in
            source?.draw(in: CGRect(origin: .zero, size: size))
            guard !stamp.text.isEmpty else { return }
            let spec = stamp.layout
            let style = spec.style
            let scale = min(size.width, size.height) / 1080
            let canvas = renderer.cgContext
            let width = min(size.width / scale * CGFloat(spec.widthFraction), CGFloat(spec.maxWidthOn1080))
            let pad = CGFloat(spec.paddingOn1080)
            let margin = CGFloat(spec.marginOn1080)
            let sidebar = style == .construction || style == .workLog
            let x = pad + (sidebar ? 10 : 0)
            let space = width - x - pad
            let light = style == .inspection || style == .property || style == .delivery
            let gap: CGFloat = style == .inspection ? 16 : 9
            var font = CGFloat(spec.fontOn1080)
            var blocks = [(NSAttributedString, CGRect)]()
            var height: CGFloat = 0
            let opts: NSStringDrawingOptions = [
                .usesLineFragmentOrigin, .usesFontLeading, .truncatesLastVisibleLine,
            ]
            repeat {
                blocks.removeAll()
                var y = pad
                for (i, row) in (stamp.lines ?? stamp.text.components(separatedBy: "\n")).enumerated() {
                    let hero = i == 0 && style != .construction
                    var text = row
                    if hero, let end = row.range(of: "  ") { text = String(row[end.upperBound...]) }
                    if hero && style == .attendance, let index = text.firstIndex(of: " ") {
                        text.replaceSubrange(index...index, with: "\n")
                    }
                    let face = UIFont.systemFont(
                        ofSize: font * (hero ? 1.35 : 1), weight: hero ? .bold : .regular)
                    let para = NSMutableParagraphStyle()
                    para.lineSpacing = 2
                    let str = NSAttributedString(
                        string: text,
                        attributes: [
                            .font: face,
                            .foregroundColor: light
                                ? UIColor(red: 28 / 255, green: 37 / 255, blue: 43 / 255, alpha: 1) : .white,
                            .paragraphStyle: para,
                        ])
                    let maxLines = hero ? 2 : (font <= 12 ? 1 : Int(spec.maxLines))
                    let h = ceil(
                        min(
                            str.boundingRect(
                                with: CGSize(width: space, height: 10000), options: opts, context: nil
                            ).height, CGFloat(maxLines) * (face.lineHeight + 2)))
                    blocks.append((str, CGRect(x: x, y: y, width: space, height: h)))
                    y += h + gap
                }
                height = y + pad - gap
                if height <= size.height / scale * CGFloat(spec.maxHeightFraction) || font <= 9 { break }
                font *= 0.9
            } while true
            let s = sample ? min(size.width * 0.71 / width, size.height * 0.72 / height) : scale
            let inset = sample ? min(size.width, size.height) * 0.065 : margin * s
            canvas.translateBy(x: inset, y: size.height - inset - height * s)
            canvas.scaleBy(x: s, y: s)
            let i = Int(style.ordinal)
            let fills: [UInt32] = [
                0xb20c_171c, 0xdc0f_2a46, 0xf0f8_f9fa, 0xd212_2823, 0, 0xf0e8_f3fa, 0xdc4b_1c24, 0xf2ff_f1cf,
                0xaf26_2330,
            ]
            let accents: [UInt32] = [
                0xfff5_bd4f, 0xff5e_c3ff, 0xffda_6a1d, 0xff64_dca7, 0xffff_ffff, 0xff33_72a7, 0xffff_837d,
                0xff8f_5815, 0xffd8_c0f9,
            ]
            func fill(_ n: UInt32) {
                UIColor(
                    red: CGFloat(n >> 16 & 255) / 255, green: CGFloat(n >> 8 & 255) / 255,
                    blue: CGFloat(n & 255) / 255, alpha: CGFloat(n >> 24) / 255
                ).setFill()
            }
            fill(fills[i])
            UIBezierPath(
                roundedRect: CGRect(x: 0, y: 0, width: width, height: height),
                cornerRadius: style == .attendance ? 28 : style == .workLog ? 6 : 16
            ).fill()
            fill(accents[i])
            func bar(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) {
                UIBezierPath(
                    roundedRect: CGRect(x: x, y: y, width: w, height: h), cornerRadius: min(h / 2, 3)
                ).fill()
            }
            switch style {
            case .construction, .workLog: bar(13, 24, 6, height - 48)
            case .attendance: bar(30, 12, 82, 6)
            case .inspection:
                bar(28, 12, width - 56, 5)
                fill(0x281c_252b)
                for (_, box) in blocks.dropLast() { bar(x, box.maxY + 8, width - x - 28, 1) }
            case .property, .delivery: bar(24, 10, width - 48, 6)
            case .safety:
                canvas.fillEllipse(in: CGRect(x: 13, y: 13, width: 10, height: 10))
                bar(28, 14, width - 56, 6)
            case .minimal: bar(28, height - 14, 82, 4)
            case .travel:
                canvas.setShadow(offset: CGSize(width: 0, height: 2), blur: 4, color: UIColor.black.cgColor)
                bar(24, height - 10, 106, 3)
            default: break
            }
            for (str, box) in blocks { str.draw(with: box, options: opts, context: nil) }
        }
    }
    static func sample(_ stamp: Stamp, size: CGSize) -> UIImage {
        render(
            size: CGSize(width: 810, height: max(1, 810 * size.height / max(1, size.width))), source: nil,
            stamp: stamp, sample: true)
    }
    static func previewSize(wide: Bool, landscape: Bool) -> CGSize {
        let size = wide ? CGSize(width: 810, height: 1440) : CGSize(width: 780, height: 1040)
        return landscape ? CGSize(width: size.height, height: size.width) : size
    }
    static func frame(_ raw: UIImage, wide: Bool, landscape: Bool = false) -> UIImage {
        let target = previewSize(wide: wide, landscape: landscape)
        let ratio = target.width / target.height
        let width = floor(min(raw.size.width, raw.size.height * ratio))
        let size = CGSize(width: width, height: floor(width / ratio))
        if size == raw.size && raw.imageOrientation == .up { return raw }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            raw.draw(
                at: CGPoint(x: (size.width - raw.size.width) / 2, y: (size.height - raw.size.height) / 2))
        }
    }
    static func preview(_ stamp: Stamp, wide: Bool = false, landscape: Bool = false) -> UIImage {
        render(size: previewSize(wide: wide, landscape: landscape), source: nil, stamp: stamp)
    }

    static func render(_ photo: UIImage, stamp: Stamp) -> UIImage {
        render(size: photo.size, source: photo, stamp: stamp)
    }
}
