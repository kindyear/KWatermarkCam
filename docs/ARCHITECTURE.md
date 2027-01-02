# 架构说明

Android 和 iPhone 通过 Kotlin Multiplatform 模块 `:shared` 复用业务规则和自定义字段表单。平台相机、存储与生命周期由各端负责，详见[跨平台客户端](MULTIPLATFORM.md)。下文描述 Android 实现。

## 单向数据流

Compose 页面发送意图给 `CameraViewModel`。ViewModel 组合 Room 和 DataStore 的 Flow；时钟与定位单独派生水印 Flow，秒级更新只驱动叠加层。它产生明确的 `CameraUiState`、`CaptureState` 和 `EditorUiState`；相机硬件能力由 `CameraController.State` 表达。UI 使用 `collectAsStateWithLifecycle`，成功与错误提示通过 Channel 传递。没有 Activity 引用进入 ViewModel，UI 不访问 DAO。

`PresetRepository` 定义业务接口，`RoomPresetRepository` 对创建、编辑、删除、置顶与排序使用 Room 事务。模板与预设分离：模板定义字段结构和布局参数，预设定义用户内容，`WatermarkContext` 定义按快门时的动态值。选择在 DataStore 中持久化，读到不存在的预设 ID 时优先选择同模板首个有效预设，否则选择其他模板的有效预设并同时修复模板/预设选择；跨数据库和 DataStore 的进程中断也可恢复。

## 预设文件库

文件夹独立于模板：`PresetFolder.parentId` 支持多级目录，`WatermarkPreset.folderId` 为空表示根目录。管理与选择页面观察全库数据，只按当前文件夹过滤，预设条目显示对应模板；相机选择仍验证模板，应用预设时同时保存模板 ID 和预设 ID。

新建预设显式选择模板并保存在当前目录。编辑草稿保留目录，不修改已有预设的模板。置顶与排序以当前文件夹为范围，允许不同模板的预设一起排序。移动、复制和删除文件夹均使用事务；删除容器时把直接预设和子文件夹移到父目录，同名子文件夹自动加序号，保留 ID 和内容。系统照片存储目录不受预设文件夹影响。

`MIGRATION_1_2` 新建文件夹表并为旧预设添加可空目录外键；旧记录留在根目录，照片表不变。目录外键使用 SET NULL，仓库额外执行显式安全上移逻辑。历史 v1/v2 schema 均保留，迁移测试从导出的 v1 schema 创建真实数据库后由 Room 迁移、校验并检查数据。

## 拍摄页主题

拍摄页与设置、预设管理共用 `MaterialTheme.colorScheme`，背景、文字、模板容器、倍率按钮、快门、定位和对焦反馈均使用语义颜色，支持动态配色及系统/浅色/深色主题。状态栏与导航栏图标根据实际主题背景亮度调整，不再强制相机页使用深色栏。

取景网格和对焦环的白色衬线保留中性色以保证照片上的对比度；水印渲染引擎的工程样式独立于应用主题，壁纸或主题变化不会改变输出照片的水印配色。

## 相机与生命周期

相机控制器封装 CameraX 的 Preview、ImageCapture、CameraSelector、CameraInfo 和 CameraControl。UI 的 AndroidView 只提供 PreviewView，控制器根据 LifecycleOwner、预览尺寸、比例和镜头绑定。DisposableEffect 只在这些输入改变时执行，水印秒更新、预设切换、闪光灯更新不会重复绑定。

Preview 和 ImageCapture 放入共享 UseCaseGroup/ViewPort，以预览实际矩形裁剪输出。比例框在竖屏使用 3:4 / 9:16，在横屏使用 4:3 / 16:9。触控对焦使用 PreviewView 的 MeteringPointFactory；缩放倍率过滤当前 min/maxZoomRatio。CameraCatalog 缓存 ProcessCameraProvider.availableCameraInfos，通过 CameraInfo.cameraSelector 选择公开镜头，以默认选择器识别主镜头。Camera2CameraInfo 只读相机 ID；physicalCameraInfos 仅用于诊断，不强行打开。intrinsicZoomRatio 用于近似相对主镜头倍率，实际缩放仍受 zoomState 限制。优先镜头/尺寸绑定失败时退回默认镜头和保守尺寸；仅不支持配置类错误临时禁用辅助镜头，瞬时错误允许重试。未调用厂商私有接口。闪光灯使用 ImageCapture flashMode，不启用 Torch。

前置预览与输出采用镜像一致策略，通过 ImageCapture.Metadata.isReversedHorizontal 记录，随后 ImageDecoder 统一规范化所有 EXIF 方向。设备方向变化更新拍摄旋转，Activity 配置重建后重新绑定正确尺寸。相机后台由 CameraX 生命周期关闭；方向传感器只在 RESUMED 状态开启，定位与秒级时钟暂停，ON_STOP 清除就绪标记，ON_START 重新确认相机状态。解绑时移除 CameraState/ZoomState 观察器和传感器监听。

ImageCapture 的候选尺寸按可用堆的预算限制，优先使用设备支持的最高安全分辨率。不会把输出降为屏幕尺寸，也不会强行显示设备未开放的 0.5 倍或长焦倍率。

## 场景模板与编辑页面

内置九个稳定模板 ID，工程模板保持 `construction-default` 及原字段 ID。`WatermarkStyle` 描述独立的 Canvas 测量/绘制风格；模板名称只用于选择和管理，快门快照不包含模板标题。`ensureTemplate` 在首次选择时事务创建该模板的默认预设，切换模板同时保存对应预设选择，不在启动时批量创建全部模板的内容。

编辑页把静态内容与自动时间/地点分组，字段可见性集中在 Bottom Sheet；输入仍根据模板定义生成，草稿不会直接修改持久实体。编辑与模板示意图是最终渲染器在 1080×1440 参考图上的水印区域缩放，不维护第二套文字排版规则。预览明确使用示例地点；真实拍摄冻结实时数据。

独立关于页使用 Material 3 主题，提供版本、离线/本机能力、权限与存储说明、第三方许可及外部项目链接；链接由系统浏览器处理，打开失败显示可读反馈。

## 水印引擎

`TemplateRegistry` 格式化稳定字段 ID，生成不可变 `WatermarkSnapshot`。预览与最终 JPEG 均调用 `WatermarkRenderer`，使用照片短边归一化字体、内边距、背景和左下角坐标。StaticLayout 支持中文测量、换行和行尾省略，最多显示配置的行数，内容过高时缩小字体。输入字段最多 500 字符。每套预设最多 12 个额外文本字段，附加到模板默认字段之后；隐藏状态与顺序在拍照快照中冻结。密集字段缩小字体后采用单行省略，保持整块水印在照片范围内。

实时预览直接在 Compose Canvas 的 nativeCanvas 上绘制，没有拍摄 UI 截图。JPEG 输出由 ImageDecoder 解码成可变软件 Bitmap，在同一 Bitmap 上直接绘制，不创建另一张全图合成层；合成、JPEG 压缩、EXIF 与媒体写入都在 IO dispatcher。解码前检查像素和剩余堆预算，OOM 转成可恢复状态，保留原图而非静默缩图。

## 保存状态机

```text
就绪 → 同步锁定快门 → 冻结水印 → 写入私有日志 → CameraX 原图
     → 高分辨率合成 → 创建/恢复 IS_PENDING URI → 写入 JPEG
     → IS_PENDING=0 → Room 照片记录 → 清理私有日志 → 就绪

合成/写入失败 → 保留原图及日志 → UI 重试/确认删除
公开照片后记录失败 → 提示系统相册已保存 → 日志保留 → 重试同一 URI 的记录
```

文件命名含毫秒和 UUID 片段。日志写入先 fsync 临时文件再原子重命名，JPEG 合成也使用临时文件。重新启动优先恢复尚未完成的拍摄，存在待保存照片时禁用新增拍摄。没有把临时缓存目录当作唯一照片副本。

## 定位与隐私

位置服务封装独立 Flow，订阅时先检查授权和系统开关，读取有测量时间的缓存、Fused 最近位置，再请求低频更新。小于两分钟且精度不超过 150 米才标记为新位置；其他有效位置内部标记 CACHED，最多沿用 24 小时；按产品要求，界面与照片只显示地点内容，不追加缓存标签。测量时间与精度仍用于有效期判断，未把旧位置改成实时 SUCCESS。地址解析失败保留经纬度，20 秒无新位置有超时状态。离开拍摄页或切后台取消订阅并移除更新。

LocationDisplay 在 DataStore 中保存附近名称或经纬度；坐标模式跳过地址解析，切换模式会重启前台订阅。附近名称取系统 Geocoder 的街道/片区或地名，无法得到名称时回退坐标，不是 POI 检索。手填地点始终优先。

`GeocodingRepository` 是提供商扩展接口，目前由 SystemGeocodingRepository 实现；Android 13+ 使用异步接口，Android 10–12 的兼容调用在 IO 上执行。无 Google Play services 时使用系统定位提供商：粗略授权仅请求网络定位，精确授权才请求 GPS，注册失败时也取消此前的监听。冻结快门快照使后续异步位置更新无法修改已拍照片。

EXIF 仅复制明确允许的曝光和基本拍摄信息，不写入 GPS；水印显示的地点由用户决定。没有后台定位、全相册读取、网络后台、账号或云服务。

## 演进约束

- 目前单 module 和一个 ViewModel 协调相关业务页面，关于页不依赖该 ViewModel，编辑草稿独立于 Room 实体。规模扩大后可以按页面拆 ViewModel，不需要拆数据库或相机引擎。
- Room schema 1、2 已导出，v1→v2 已有显式 Migration；任何后续升级需保留历史 schema 并执行迁移测试。
- 预设字段 JSON 无扩展项仍写 schemaVersion=1，有自定义字段写 version=2；读端支持两者，未知版本报错。Room 数据库仍为 v2，不需要表结构迁移。自定义字段保存稳定 custom: UUID、名称、内容、可见性和数组顺序；旧调用省略扩展字段时保留原内容，不能使用 destructive migration。
- 拍摄日志保存样式枚举与归一化参数，旧日志缺省样式为工程样式；未知样式报错并保留原始结果。拍摄日志与照片记录保留模板/预设 ID，删除预设不删除已生成照片；历史水印像素已冻结，不依赖预设仍存在。

删除预设只在整个文件库为空时补建一套默认工程；某模板为空是正常状态，启动不补回已删除模板的预设。主动再次选择该模板时才按需创建。当前选择由同一个 Flow 订阅从提交后的列表修复，避免删除协程读取已变化的 UI 状态导致选择修复遗漏。

相机探测参考官方 [CameraX 配置](https://developer.android.com/media/camera/camerax/configuration)、[CameraInfo](https://developer.android.com/reference/androidx/camera/core/CameraInfo) 与 [Android camera-samples](https://github.com/android/camera-samples)。辅助镜头倍率来自公开的 intrinsicZoomRatio，表示视场的近似相对值，不能视为厂商确认的物理焦段。

## 原生启动页

MainActivity 在 super.onCreate 前调用 installSplashScreen，入口主题使用 Theme.SplashScreen，并通过 postSplashScreenTheme 交接到 Compose 原主题。使用带透明留白的独立 VectorDrawable：圆形底衬及品牌图形完整落在系统安全圆内，避免 layer-list 与系统二次遮罩造成削角，图形沿用桌面 foreground 的品牌路径，背景通过 values/values-night 跟随系统明暗。AndroidX core-splashscreen 1.2.0 兼容 API 29/30，API 31+ 使用系统实现。

KeepOnScreenCondition 只读主线程启动标志和单调时钟，Compose SideEffect 同步初始数据 loading 状态；不执行 IO、不等待相机权限或相机打开。数据就绪立即交接，最长等待 2 秒后展示已有加载/错误界面，避免数据库问题把应用永久留在启动页。启动窗口随系统主题，应用进入后仍按 DataStore 的外观设置和动态颜色渲染。

Android 12+ 使用 AnimatedVectorDrawable，实现整体轻微缩放、镜头与水印卡片依次显现；旧系统使用同形静态图标。退出窗口采用 180ms 淡出，尊重系统关闭动画的设置，没有为播放动画增加固定启动等待。

参考 [官方 SplashScreen 指南](https://developer.android.com/develop/ui/views/launch/splash-screen) 与 [AndroidX Core 稳定版记录](https://developer.android.com/jetpack/androidx/releases/core)。

## 首次授权与照片图库

InitialPermissions 只在初始数据加载完成、DataStore 首次介绍标记未处理时出现。用户同意后，通过 RequestMultiplePermissions 一次提交 CAMERA、COARSE 和 FINE；系统仍按权限组分别询问。选择稍后或提交请求都会保存介绍标记。授权回调刷新相机权限状态，定位只有获得粗略或精确授权才自动启用；拒绝定位不阻塞相机。后续权限变动由前台恢复检查与原手动入口处理。

图库只观察 PhotoRepository 暴露的本应用记录；按日期的 LazyVerticalStaggeredGrid、HorizontalPager 与缩略图带使用稳定照片 ID。预览在 IO 解码最长边 2400 像素；手势以实际 Fit 图像边界限制平移，支持 1–6× 双指缩放与双击。未缩放时保留翻页手势，缩放后单指平移。系统分享使用 ACTION_SEND、ClipData 与临时只读 URI 授权，打开前检查 URI 可访问。

PhotoEdits 是非破坏性的旋转/翻转/居中裁剪/颜色配方。PhotoEditEngine 供低分辨率预览与原分辨率输出共用；输出最多分配来源和裁剪后两张 Bitmap，解码前评估双图内存预算。预览渲染在 Default，解码、压缩、EXIF 与写入在 IO。编辑在独立草稿中进行，退出脏草稿需确认。

保存副本使用现有 CaptureState 并发锁与持久化日志；原图 URI 从不覆盖。副本已经含原水印像素，因此日志 visible=false、无新水印行，避免重复盖章。准备阶段失败保留原图；副本渲染完成后，发布或记录失败保留副本 JPEG/日志，重启或重试沿用同一 URI。尺寸、方向与可允许的拍摄 EXIF 被保留/修正，GPS 和私有设备信息仍排除。

## 新功能维护路径

|层|责任与约束|
|---|---|
|domain|保持 Kotlin 纯逻辑，不直接依赖 Android、Compose 或持久化|
|core|平台能力、设计系统、照片落盘和企业协议，不反向导入 feature 或 navigation|
|data|仓库及持久化适配，不调用界面|
|feature|屏幕、状态和 ViewModel。权限引导在 feature/permissions，刷新信号在 core/permissions。事件交给仓库，避免在 Compose 做网络和磁盘写入|
|navigation / di|应用装配、路由和依赖注入|

企业队列使用 EnterpriseRepository 编排，UploadIndex 管 Room 和日志索引，UploadCopies 管文件生命周期，EnterpriseUploadWorker 管联网约束和调度，SyncHealth 管纯统计。详见 [企业服务契约](ENTERPRISE.md)。会话与配置、拍摄预览和相册仍为重点维护区，按业务修改逐步提取可单测逻辑。

新功能先确定数据归属、失败行为和回退策略，再写协议与状态测试。评审需要覆盖取消、进程重启、拒绝授权、重复上传和身份切换。运行 python3 scripts/check_architecture.py、./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug，Room 变化提交导出 schema。静态门禁检查显式 import，不能代替运行时和完整依赖图审查。设备用例只用独立验证包与隔离后台。
