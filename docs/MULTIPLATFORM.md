# 跨平台客户端

Android 继续由 `:app` 交付。iPhone 个人模式支持横竖屏前后摄像头、闪光灯、点按对焦与测光、双指及分档数字变焦、时间与可选坐标、九套内置模板、预设文件夹、搜索、复制、置顶、附近地址反查和自定义字段。每个预设可添加 12 个自定义字段，支持显隐、排序和删除。模板经确认后生效，编辑页通过“保存并使用”提交草稿。首次读取旧版字段时沿用名称和内容，保留旧键。

照片成功加入相册后，应用在 Application Support 中单独记录缩略图、拍摄时间、预设名和水印文字，按日期分组，按需加载缩略图。此记录独立于相册，删除相册原图不会删除记录。实时坐标默认关闭，启用后手填地点优先，定位超过 60 秒时不写入坐标。

## 代码边界

- `shared/src/commonMain` 提供水印行过滤、布局模型、字段编辑控件、授权状态机、模板目录、围栏、照片保留策略和 RGB 水印编解码。纯业务代码不引用平台 SDK。共享测试在 `commonTest`。
- `shared/src/iosMain` 将 Compose 编辑器作为 UIViewController 暴露给 Swift。Xcode 在编译 Swift 前由 Gradle 生成静态框架 WatermarkShared。无需 CocoaPods。
- `iosApp/Sources` 使用 SwiftUI 编排个人模式，AVFoundation 在串行队列配置相机，按下快门时冻结文字和时间。PhotoStamp 在预览与实际输出使用同一套布局。拍摄时仅申请添加到相册。查看原图、分享、删除和核验副本时才请求读取权限。保存失败的图片仅暂存在内存中，退出应用前应重试。
- Android 保留 CameraX、Room、DataStore、企业凭据与上传队列。两端均复用 PersonalCatalog 的模板、字段顺序、布局参数和自定义字段输入控件。Android 资源 ID 只在 Android 端解析。

## iPhone 企业模式

正式版使用 HTTPS 服务地址，可通过扫码或账号绑定。Android 和 iOS 调试版额外接受 10.x.x.x、192.168.x.x、127.0.0.1 和 localhost 的 HTTP 地址。手机上的 localhost 指手机自身。确认连接前检查服务地址和明文传输提示，仅在可信测试网络使用测试账号。绑定后企业信息会持续提示连接不安全。相机和定位由系统授权。企业页面展示姓名、部门、角色、有效期、授权项目、可用水印路径与同步记录。管理员设为强制项目时不能自行切换。客户端兼容码 6 对应当前 Android 协议，更新入口使用企业下发的 HTTPS 地址。部署时要确认链接适用于 iPhone。

- EnterpriseStore 负责配置、预领、同步和解绑。EnterpriseProtocol 在 HTTP 边界解析响应，凭据保存在设备 Keychain。下载资源时校验应用内固定清单，提交配置前复核服务端版本。
- EnterpriseRenderer 用 JavaScriptCore 运行固定摘要的绘制引擎，CoreGraphics 绘制路径与 Logo。模板只作为数据。服务端下发隐藏载荷时使用共享编解码器，最终 JPEG 用于摘要、系统相册与重传。水印不能单独证明现场真实性。
- EnterpriseQueue 首次原子提交包含完整 JPEG 的日志。更新时先保存并核对不可变原片，再提交状态。同步成功需要编号、SHA-256 和确认标志匹配。企业缩略图按服务、设备与账号隔离。旧版可识别但没有归属信息的企业记录保持原文件，从个人列表隐藏。

## 界面与操作

以下为 iOS 模拟器渲染的页面。模板图与 Android 共用场景素材，示例字段仅用于模板预览。企业服务截图展示未绑定状态。

| 设置 | 模板 | 编辑水印 |
| --- | --- | --- |
| ![设置](assets/ios/settings.jpg) | ![模板](assets/ios/templates.jpg) | ![编辑](assets/ios/editor.jpg) |

[内容预设](assets/ios/presets.jpg) · [外观与主题](assets/ios/theme.jpg) · [企业服务](assets/ios/enterprise.jpg) · [关于](assets/ios/about.jpg)

- 顶栏提供闪光、画幅、网格和设置。切换 4:3 和 16:9 时成片与预览一起裁切。点按取景器对焦，双指缩放，长按切换镜头按钮选择设备可用镜头。
- 个人工具栏提供模板、编辑水印、预设。企业模式显示项目、同步状态和水印入口。企业目录和删除权限分别使用共享 EnterpriseTemplateCatalog、LocalPhotoPolicy。
- 照片记录按日期和数量筛选，支持长按多选、分享和删除确认。详情页支持左右滑动、双击放大、双指缩放和一键复位。个人照片可裁切、旋转、翻转和调色，保存为副本。企业原片禁止覆盖。删除企业相册副本前重新联网确认权限，不移除云端原片和队列。
- 新记录保存 Photos 的本地标识。旧记录缺少该标识时仅显示缩略图，不猜测原图归属。释放私有副本需手动发起，核对账号、上传回执、相册和私有原片摘要后才移除 JPEG。

[相机偏好](assets/ios/camera.jpg) · [水印与位置](assets/ios/location.jpg) · [相册权限](assets/ios/privacy.jpg) · [照片记录](assets/ios/gallery.jpg) · [历史记录详情](assets/ios/detail.jpg) · [照片编辑](assets/ios/photo-editor.jpg)

相机在界面旋转完成后更新取景方向，包括宽高不变的左右横屏切换。AVFoundation 在提交拍摄时固定角度。个人和企业使用相同的裁切比例，先归正图片再绘制水印。相册使用文件导入和原始资源读取，避免重新编码改变回执对应的 JPEG 字节。

## 平台差异

iOS 使用原生导航、系统相册与分享面板，主题提供六种配色，Android 的壁纸动态取色仅在支持的 Android 设备生效。iPhone 跟随系统界面方向，支持左右横屏。横屏时拍摄控件和编辑工具位于画面右侧。相机在前台取景时保持屏幕常亮，离开后恢复系统自动锁屏。个人水印按相同版式和颜色绘制，字体栅格化受系统影响。

拍摄后、回到前台、网络恢复和手动同步会触发上传，前台周期为 90 秒。进入后台提交需要网络的 BGProcessingTask，由系统选择执行时间。锁屏保护的凭据与文件需解锁后访问。系统不保证后台执行频率。

## 本地构建

使用 JDK 21、仓库的 Gradle Wrapper 和 Android SDK 37。iOS 另需 macOS 与完整 Xcode。首次构建会下载 Kotlin/Native 工具链。

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
python3 scripts/check_architecture.py
./gradlew :shared:jvmTest :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug
xcodebuild -project iosApp/KWatermarkCam.xcodeproj -scheme KWatermarkCam \
  -configuration Debug -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

免签名构建仅验证编译和链接。真机运行时打开 `iosApp/KWatermarkCam.xcodeproj`，选择 KWatermarkCam 的 Signing & Capabilities，选择开发团队及可用的唯一 Bundle ID，选择 iOS 17 或更高版本的 iPhone 后运行。不要提交个人签名信息。

## 真机验收

连接已签名开发设备后运行以下命令。测试使用隔离的 UserDefaults 和临时目录，已有相机权限时才验证镜头切换与数字变焦，不会按快门或写入系统相册。

```bash
xcodebuild -project iosApp/KWatermarkCam.xcodeproj -scheme KWatermarkCam \
  -destination "id=$DEVICE_ID" -configuration Debug test
```

以下流程需要交互验证。

1. 首次启动按系统提示允许相机，检查取景方向和比例。拒绝权限后返回系统设置授权，再进入应用确认恢复。
2. 编辑中文、长文本和空内容，保存后重启核对预览。选择放弃修改应保留原值。
3. 拍摄时对照相册中的文字、时间、方向、清晰度与边距。拒绝添加照片后允许权限，再重试保存同一张照片。
4. 验证连续拍摄、切后台、锁屏恢复与小屏键盘遮挡。模拟器不能替代真实摄像头验收。


## 可选集成测试

LocalTransport 仅编入测试目标。Debug 下的 XCTest 使用独立 Keychain 服务名、队列和照片日志目录。使用隔离的回环企业 API 和独立 MySQL 测试库，启用隐藏水印并提供测试成员 worker。切勿使用生产账号。将固定清单对应的绘制资源放入测试应用 Documents/sdk-fixture。

- 模拟器在 Documents 下准备 localhost-test-port 和 localhost-test-password 两个纯文本文件，测试后移走。测试使用本机回环 HTTP。
- 真机在 Documents 下准备相同的两个文件，运行 `python3 scripts/ios_fixture_relay.py <设备标识> <隔离服务端口>` 后启动 XCTest。脚本通过 devicectl 转发到 Mac 回环服务，只传合成企业样本。真机测试退出时移除凭据文件。若测试被强制终止，应检查并移走残留的测试文件。
- 超期场景使用 localhost-test-ticket 替代密码，内容为隔离后台一次性绑定票据。测试用 Vision 识别生成的二维码，后台测试夹具需在预领后将测试记录的 syncBefore 设为过去，并通过 upload-reviews 接口批准申请。常规口令测试不需要修改日期。
- 真机相机测试需要已有相机授权，拍摄结果仅驻留内存。相册测试需已有读写权限和 Documents/kw-test-photo-once 一次性标记，会添加一张标注可删除的合成图。默认不删除相册资产。只有另行明确允许删除测试并提供 kw-delete-once 标记时，才会为本轮唯一标识和摘要匹配的样图调用系统删除确认。缺少条件时跳过对应测试。
- testOpticalBinding 需要 kw-optical-once 标记和外部测试二维码，识别后不提交绑定。testRealForegroundRecovery 需要 kw-background-once 标记，出现 KWC_READY_TO_BACKGROUND 后用 devicectl 切换到系统设置，等待 3 秒再切回应用。两项标记均置于测试应用 Documents 下，只消费一次。

[双端页面对照与测试范围](verification/ios-parity.md)
