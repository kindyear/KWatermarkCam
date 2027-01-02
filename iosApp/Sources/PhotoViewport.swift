import SwiftUI

struct PhotoViewport: View {
    let image: UIImage
    let page: (Int) -> Void
    @State private var scale: CGFloat = 1
    @State private var reset = 0
    @State private var magnify = 0
    var body: some View {
        PhotoCanvas(image: image, page: page, scale: $scale, reset: reset, magnify: magnify)
            .overlay(alignment: .bottomTrailing) {
                if scale > 1.01 {
                    HStack {
                        Button {
                            reset += 1
                        } label: {
                            Label(
                                String(format: "%.1f×", scale),
                                systemImage: "arrow.down.right.and.arrow.up.left"
                            )
                            .font(.caption.bold()).padding(12).background(.black.opacity(0.65), in: Capsule())
                        }.accessibilityLabel("还原缩放")
                        Button {
                            magnify += 1
                        } label: {
                            Image(systemName: "plus.magnifyingglass").frame(width: 44, height: 44).background(
                                .black.opacity(0.65), in: Circle())
                        }.accessibilityLabel("放大").disabled(scale >= 6)
                    }.padding(8)
                }
            }
    }
}

private struct PhotoCanvas: UIViewRepresentable {
    let image: UIImage
    let page: (Int) -> Void
    @Binding var scale: CGFloat
    let reset: Int
    let magnify: Int
    func makeUIView(context: Context) -> PhotoScroll {
        let view = PhotoScroll()
        view.picture.image = image
        view.changed = { scale = $0 }
        return view
    }
    func updateUIView(_ view: PhotoScroll, context: Context) {
        view.page = page
        if view.reset != reset {
            view.reset = reset
            view.setZoomScale(1, animated: !UIAccessibility.isReduceMotionEnabled)
        } else if view.magnify != magnify {
            view.magnify = magnify
            view.setZoomScale(
                min(view.maximumZoomScale, view.zoomScale * 1.5),
                animated: !UIAccessibility.isReduceMotionEnabled)
        }
    }
}

final class PhotoScroll: UIScrollView, UIScrollViewDelegate {
    let picture = UIImageView()
    var page: ((Int) -> Void)?
    var changed: ((CGFloat) -> Void)?
    var reset = 0
    var magnify = 0
    private var viewport = CGSize.zero
    override init(frame: CGRect) {
        super.init(frame: frame)
        delegate = self
        maximumZoomScale = 6
        contentInsetAdjustmentBehavior = .never
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        addSubview(picture)
        let tap = UITapGestureRecognizer(target: self, action: #selector(doubleTap))
        tap.numberOfTapsRequired = 2
        addGestureRecognizer(tap)
        for direction: UISwipeGestureRecognizer.Direction in [.left, .right] {
            let swipe = UISwipeGestureRecognizer(target: self, action: #selector(swiped))
            swipe.direction = direction
            addGestureRecognizer(swipe)
        }
    }
    required init?(coder: NSCoder) { nil }
    override func layoutSubviews() {
        super.layoutSubviews()
        guard let image = picture.image, viewport != bounds.size, !bounds.isEmpty else { return }
        viewport = bounds.size
        setZoomScale(1, animated: false)
        let fit = min(viewport.width / image.size.width, viewport.height / image.size.height)
        picture.frame = CGRect(x: 0, y: 0, width: image.size.width * fit, height: image.size.height * fit)
        contentSize = picture.bounds.size
        centerPhoto()
    }
    private func centerPhoto() {
        let x = max(0, (bounds.width - picture.frame.width) / 2)
        let y = max(0, (bounds.height - picture.frame.height) / 2)
        contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x)
        if zoomScale == 1 { contentOffset = CGPoint(x: -x, y: -y) }
    }
    func viewForZooming(in scrollView: UIScrollView) -> UIView? { picture }
    func scrollViewDidZoom(_ scrollView: UIScrollView) {
        centerPhoto()
        let value = zoomScale
        DispatchQueue.main.async { [weak self] in self?.changed?(value) }
    }
    override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer is UISwipeGestureRecognizer { return zoomScale <= 1.01 && !isZooming }
        if gestureRecognizer === panGestureRecognizer && zoomScale <= 1.01
            && panGestureRecognizer.numberOfTouches == 1
        {
            return false
        }
        return super.gestureRecognizerShouldBegin(gestureRecognizer)
    }
    @objc private func swiped(_ gesture: UISwipeGestureRecognizer) {
        page?(gesture.direction == .left ? 1 : -1)
    }
    @objc private func doubleTap(_ tap: UITapGestureRecognizer) {
        toggleZoom(at: tap.location(in: picture), animated: !UIAccessibility.isReduceMotionEnabled)
    }
    func toggleZoom(at point: CGPoint, animated: Bool) {
        if zoomScale > 1.01 {
            setZoomScale(1, animated: animated)
            return
        }
        let w = bounds.width / 2.5
        let h = bounds.height / 2.5
        zoom(to: CGRect(x: point.x - w / 2, y: point.y - h / 2, width: w, height: h), animated: animated)
    }
}
