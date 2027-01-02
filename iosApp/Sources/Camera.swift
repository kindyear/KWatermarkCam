import AVFoundation
import Photos
import SwiftUI

final class Camera: NSObject, ObservableObject, AVCapturePhotoCaptureDelegate {
    var rotationAngle: CGFloat = 90
    private let captureHandler: ((UIImage) -> Void)?
    init(captureHandler: ((UIImage) -> Void)? = nil) {
        self.captureHandler = captureHandler
        super.init()
    }
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "cn.kindyear.camera")
    private let output = AVCapturePhotoOutput()
    private var pendingCapture:
        (id: Int64, stamp: Stamp, date: Date, corporate: CorporateShot?, wide: Bool, landscape: Bool)?
    private var originalJPEG: Data?
    private var savedAsset: String?
    @Published private(set) var queued = 0
    private var pendingSave: (stamp: Stamp, date: Date, journal: PhotoJournal, code: String?, allowed: Bool)?
    @Published private(set) var front = false
    @Published private(set) var zoom: CGFloat = 1
    @Published var exposure = 0
    var wide = false
    var flashMode = 0
    var defaultFront = false
    var lenses: [AVCaptureDevice] {
        AVCaptureDevice.DiscoverySession(
            deviceTypes: [.builtInWideAngleCamera, .builtInUltraWideCamera, .builtInTelephotoCamera],
            mediaType: .video, position: .unspecified
        ).devices
    }
    func photoOutput(
        _ output: AVCapturePhotoOutput, willCapturePhotoFor resolvedSettings: AVCaptureResolvedPhotoSettings
    ) {
        DispatchQueue.main.async { self.exposure += 1 }
    }
    @Published private(set) var hasFlash = false
    @Published private(set) var maxZoom: CGFloat = 1

    private func updateLens(_ device: AVCaptureDevice) {
        let limit = min(device.maxAvailableVideoZoomFactor, 5)
        if device.videoZoomFactor != 1 {
            do {
                try device.lockForConfiguration()
                device.videoZoomFactor = 1
                device.unlockForConfiguration()
            } catch { /* Keep the actual zoom when the device is busy. */  }
        }
        let actual = device.videoZoomFactor
        DispatchQueue.main.async {
            self.front = device.position == .front
            self.zoom = actual
            self.maxZoom = limit

            self.hasFlash = device.hasFlash
        }
    }

    func applyDefaultLens() {
        let desired: AVCaptureDevice.Position = defaultFront ? .front : .back
        queue.async {
            guard let previous = self.session.inputs.first as? AVCaptureDeviceInput,
                let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: desired),
                let input = try? AVCaptureDeviceInput(device: device)
            else { return }
            self.session.beginConfiguration()
            defer { self.session.commitConfiguration() }
            self.session.removeInput(previous)
            if self.session.canAddInput(input) {
                self.session.addInput(input)
                self.updateLens(device)
            } else if self.session.canAddInput(previous) {
                self.session.addInput(previous)
            }
        }
    }
    func flip(to lens: AVCaptureDevice? = nil) {
        guard ready, !busy else { return }
        ready = false
        queue.async {
            defer {
                let running = self.session.isRunning && !self.session.inputs.isEmpty
                DispatchQueue.main.async { self.ready = self.active && running }
            }
            guard let previous = self.session.inputs.first as? AVCaptureDeviceInput,
                let device = lens
                    ?? AVCaptureDevice.default(
                        .builtInWideAngleCamera, for: .video,
                        position: previous.device.position == .front ? .back : .front),
                let next = try? AVCaptureDeviceInput(device: device)
            else {
                self.finish("另一侧相机不可用")
                return
            }
            self.session.beginConfiguration()

            self.session.removeInput(previous)
            guard self.session.canAddInput(next) else {
                if self.session.canAddInput(previous) { self.session.addInput(previous) }
                self.session.commitConfiguration()
                self.finish("镜头切换失败")
                return
            }
            self.session.addInput(next)
            self.session.commitConfiguration()
            self.updateLens(device)
        }
    }

    func focus(at point: CGPoint) {
        guard ready, !busy, (0...1).contains(point.x), (0...1).contains(point.y) else { return }
        queue.async {
            guard let device = (self.session.inputs.first as? AVCaptureDeviceInput)?.device else { return }
            do {
                try device.lockForConfiguration()
                defer { device.unlockForConfiguration() }
                if device.isFocusPointOfInterestSupported && device.isFocusModeSupported(.continuousAutoFocus)
                {
                    device.focusPointOfInterest = point
                    device.focusMode = .continuousAutoFocus
                }
                if device.isExposurePointOfInterestSupported
                    && device.isExposureModeSupported(.continuousAutoExposure)
                {
                    device.exposurePointOfInterest = point
                    device.exposureMode = .continuousAutoExposure
                }
            } catch { DispatchQueue.main.async { self.message = "暂时无法调整对焦" } }
        }
    }

    func setZoom(_ value: CGFloat) {
        guard ready, !busy else { return }
        let target = min(maxZoom, max(1, value))
        queue.async {
            guard let device = (self.session.inputs.first as? AVCaptureDeviceInput)?.device else { return }
            do {
                try device.lockForConfiguration()
                defer { device.unlockForConfiguration() }
                device.videoZoomFactor = min(device.maxAvailableVideoZoomFactor, target)
                DispatchQueue.main.async { self.zoom = device.videoZoomFactor }
            } catch { DispatchQueue.main.async { self.message = "暂时无法调整焦距" } }
        }
    }
    private var active = false
    @Published private(set) var savedCount = 0
    @Published private(set) var ready = false
    @Published private(set) var busy = false
    @Published var message: String?
    @Published private(set) var retryImage: UIImage?

    func start() {
        active = true
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { [weak self] _ in
                DispatchQueue.main.async { if self?.active == true { self?.start() } }
            }
        case .authorized:
            queue.async {
                if self.session.inputs.isEmpty {
                    guard
                        let device = AVCaptureDevice.default(
                            .builtInWideAngleCamera, for: .video, position: self.defaultFront ? .front : .back
                        ),
                        let input = try? AVCaptureDeviceInput(device: device),
                        self.session.canAddInput(input)
                    else {
                        self.finish("后置相机不可用，请在 iPhone 上打开。")
                        return
                    }
                    self.session.beginConfiguration()
                    self.session.sessionPreset = .photo
                    self.session.addInput(input)
                    guard self.session.canAddOutput(self.output) else {
                        self.session.removeInput(input)
                        self.session.commitConfiguration()
                        self.finish("无法配置照片输出。")
                        return
                    }
                    self.session.addOutput(self.output)
                    self.session.commitConfiguration()
                    self.updateLens(device)
                }
                if !self.session.isRunning { self.session.startRunning() }
                let running = self.session.isRunning
                DispatchQueue.main.async { self.ready = self.active && running }
            }
        default:
            ready = false
            message = "请在系统设置中允许相机权限。"
        }
    }

    func stop() {
        active = false
        ready = false
        queue.async { if self.session.isRunning { self.session.stopRunning() } }
    }

    func takePhoto(stamp: Stamp, date: Date, corporate: CorporateShot? = nil) {
        guard ready, !busy, retryImage == nil else { return }
        busy = true
        let useFlash: AVCaptureDevice.FlashMode = flashMode == 2 ? .auto : flashMode == 1 ? .on : .off
        let wide = self.wide
        let angle = rotationAngle
        queue.async {
            guard self.session.isRunning, let connection = self.output.connection(with: .video),
                connection.isActive
            else {
                self.finish("相机暂不可用，请重试。")
                return
            }
            let settings = AVCapturePhotoSettings()
            if self.output.supportedFlashModes.contains(useFlash) { settings.flashMode = useFlash }
            guard connection.isVideoRotationAngleSupported(angle) else {
                self.finish("当前镜头无法使用这个方向，请旋转设备后重试。")
                return
            }
            connection.videoRotationAngle = angle
            self.pendingCapture = (
                settings.uniqueID, stamp, date, corporate, wide, angle == 0 || angle == 180
            )
            if connection.isVideoMirroringSupported {
                connection.automaticallyAdjustsVideoMirroring = false
                connection.isVideoMirrored =
                    (self.session.inputs.first as? AVCaptureDeviceInput)?.device.position == .front
            }
            self.output.capturePhoto(with: settings, delegate: self)
        }
    }

    func photoOutput(
        _ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?
    ) {
        let id = photo.resolvedSettings.uniqueID
        let data = error == nil ? photo.fileDataRepresentation() : nil
        queue.async {
            guard let capture = self.pendingCapture, capture.id == id else { return }
            self.pendingCapture = nil
            guard let data, let raw = UIImage(data: data) else {
                self.finish("无法读取相机照片，请重试。")
                return
            }
            let source = PhotoStamp.frame(raw, wide: capture.wide, landscape: capture.landscape)
            let stamped: UIImage
            var original: Data?
            if let shot = capture.corporate {
                do { (stamped, original) = try shot.process(source) } catch {
                    self.finish("企业照片生成失败，未保存：" + error.localizedDescription)
                    return
                }
            } else {
                stamped = PhotoStamp.render(source, stamp: capture.stamp)
            }
            let jpeg = original
            DispatchQueue.main.async {
                if let handler = self.captureHandler, jpeg == nil {
                    self.busy = false
                    handler(stamped)
                    return
                }
                self.originalJPEG = jpeg
                if jpeg != nil { self.queued += 1 }
                self.pendingSave = (
                    capture.stamp, capture.date, PhotoJournal.forOwner(capture.corporate?.owner),
                    capture.corporate?.ticket.text("id"), capture.corporate?.allowDelete ?? false
                )
                self.save(stamped)
            }
        }
    }

    // A failed capture may skip the processing callback entirely.
    func photoOutput(
        _ output: AVCapturePhotoOutput,
        didFinishCaptureFor resolvedSettings: AVCaptureResolvedPhotoSettings, error: Error?
    ) {
        let id = resolvedSettings.uniqueID
        queue.async {
            guard self.pendingCapture?.id == id else { return }
            self.pendingCapture = nil
            self.finish("拍摄失败，请重试。")
        }
    }

    // Album insertion and journal publication are separate commits. Retry only the missing commit.
    func save(_ image: UIImage) {
        guard let receipt = pendingSave else { return }
        busy = true
        retryImage = image
        let jpeg = originalJPEG
        Task { @MainActor in
            defer { busy = false }
            do {
                if savedAsset == nil {
                    let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
                    try requireClient(status == .authorized || status == .limited, "请允许添加照片到相册，然后重试保存。")
                    let data = await Task.detached { jpeg ?? image.jpegData(compressionQuality: 0.96) }.value
                    guard let data else { throw ClientError("照片编码失败") }
                    savedAsset = try await Album.insertJPEG(data)
                }
                let asset = savedAsset
                try await Task.detached {
                    try receipt.journal.record(
                        image: image, stamp: receipt.stamp, date: receipt.date, asset: asset,
                        code: receipt.code, allowDelete: receipt.allowed)
                }.value
                savedAsset = nil
                pendingSave = nil
                originalJPEG = nil
                retryImage = nil
                savedCount += 1
            } catch { message = savedAsset == nil ? error.localizedDescription : "照片已写入相册，重试只会补写本机记录。" }
        }
    }
    func discardRetry() {
        guard !busy else { return }
        savedAsset = nil
        pendingSave = nil
        originalJPEG = nil
        retryImage = nil
    }

    private func finish(_ reason: String) {
        DispatchQueue.main.async {
            self.busy = false
            self.message = reason
        }
    }
}

final class PreviewView: UIView {
    weak var camera: Camera?
    private var initialZoom: CGFloat = 1
    private let indicator = UIView(frame: CGRect(x: 0, y: 0, width: 58, height: 58))
    override func layoutSubviews() {
        super.layoutSubviews()
        alignPreview()
    }
    override func didMoveToWindow() {
        super.didMoveToWindow()
        alignPreview()
    }
    static func angle(for orientation: UIInterfaceOrientation) -> CGFloat {
        switch orientation {
        case .landscapeRight: return 0
        case .landscapeLeft: return 180
        case .portraitUpsideDown: return 270
        default: return 90
        }
    }
    func alignPreview() {
        guard let scene = window?.windowScene else { return }
        let orientation: UIInterfaceOrientation
        if #available(iOS 26, *) {
            orientation = scene.effectiveGeometry.interfaceOrientation
        } else {
            orientation = scene.interfaceOrientation
        }
        guard orientation != .unknown else { return }
        let angle = Self.angle(for: orientation)
        camera?.rotationAngle = angle
        if let connection = preview.connection, connection.isVideoRotationAngleSupported(angle),
            connection.videoRotationAngle != angle
        {
            connection.videoRotationAngle = angle
        }
    }
    func attach(_ camera: Camera) {
        self.camera = camera
        preview.session = camera.session
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(focus)))
        addGestureRecognizer(UIPinchGestureRecognizer(target: self, action: #selector(pinch)))
        indicator.isUserInteractionEnabled = false
        indicator.layer.borderColor = UIColor.systemYellow.cgColor
        indicator.layer.borderWidth = 1.5
        indicator.layer.cornerRadius = 8
        indicator.alpha = 0
        addSubview(indicator)
    }
    @objc private func focus(_ gesture: UITapGestureRecognizer) {
        guard let camera, camera.ready, !camera.busy else { return }
        let location = gesture.location(in: self)
        camera.focus(at: preview.captureDevicePointConverted(fromLayerPoint: location))
        indicator.center = location
        indicator.layer.removeAllAnimations()
        indicator.alpha = 1
        UIView.animate(withDuration: 0.3, delay: 0.7, options: [.allowUserInteraction]) {
            self.indicator.alpha = 0
        }
    }
    @objc private func pinch(_ gesture: UIPinchGestureRecognizer) {
        guard let camera else { return }
        if gesture.state == .began { initialZoom = camera.zoom }
        if gesture.state == .changed { camera.setZoom(initialZoom * gesture.scale) }
    }
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
}

final class PreviewController: UIViewController {
    let finder = PreviewView()
    override func loadView() { view = finder }
    // A 180° landscape flip keeps identical bounds, so layoutSubviews may never run.
    override func viewWillTransition(to size: CGSize, with coordinator: UIViewControllerTransitionCoordinator)
    {
        super.viewWillTransition(to: size, with: coordinator)
        coordinator.animate(alongsideTransition: nil) { [weak self] _ in self?.finder.alignPreview() }
    }
}

struct Viewfinder: UIViewControllerRepresentable {
    @ObservedObject var camera: Camera
    func makeUIViewController(context: Context) -> PreviewController {
        let controller = PreviewController()
        controller.finder.attach(camera)
        controller.finder.preview.videoGravity = .resizeAspectFill
        return controller
    }
    func updateUIViewController(_ controller: PreviewController, context: Context) {
        controller.finder.alignPreview()
    }
}
