# 企业模式

入口：设置 → 高级功能 → 企业服务。填写后台 HTTPS 地址、账号、密码激活，下载企业授权项目、已发布模板、固定绘制引擎与字体。可切换授权项目、选择企业模板、填写允许修改的字段。管理员强制指定的项目和锁定字段不可更改。

原有内置水印模板、个人预设和离线拍摄不变。企业模式使用独立数据目录，关闭企业模式后恢复个人模板。

企业绘制使用 `core/enterprise/EnterpriseRenderer.kt`：运行与企业后台相同的固定 JavaScript 引擎，生成同一份矢量场景，再由原生 Canvas 画入最终照片。APK 仅附带 `app/src/main/assets/enterprise-sdk/manifest.json` 资源摘要清单，约 32.3 MiB 的企业字体和引擎仅在激活时下载，逐文件校验 SHA-256。后台代码位于相邻 `KWatermarkCam-Enterprise` 项目，标准说明为其中 `docs/WATERMARK_STANDARD.md`。

拍摄前需要有合法离线编号。项目、模板版本、字段内容和防伪码在拍摄日志中冻结，拍摄后先保存私有原片队列，联网由 WorkManager 自动补传。只有服务端回执编号和最终 JPEG 摘要都一致才标记成功。设置页可查看待同步数量与失败原因；未同步和无删除权限的企业照片不能在应用内删除，企业原片不能被编辑覆盖。系统相册只是副本，删除系统副本不影响私有上传队列。

首次激活和资源同步需要联网。授权时间使用服务端校准时间与单调时钟，设备重启后需要先联网重新校准才能继续拍摄，已拍照片仍可补传。令牌使用 Android Keystore 加密，密码不保存。正式构建仅接受 HTTPS，调试构建允许局域网 HTTP 便于联调。

`EnterpriseIntegrationTest` 使用 Android 15 / API 35 模拟器和隔离 MySQL fixture 验证：实际 CameraX 企业拍摄、防伪码原图查询、WebView 与服务端场景一致、私有队列重建、网络失败留存和恢复补传、删除限制。当前证据见 `docs/verification/enterprise/`；这不是物理手机全机型验收或正式发布。


## 2026-10-26 企业授权、目录与隐藏水印契约

服务端下发 `config.user.departmentId`、可选 `config.department`，水印包追加 `templateFolders` 及模板 `folderId/enabled`。旧服务端缺失目录仍显示平面模板。文件夹是管理结构，不授予使用权限；客户端展示服务端授权集合与项目范围的交集。目录或模板移动、停用、删除、部门授权变化必须提升policy版本。收到版本变化后重新下载校验包，替换模板目录；不能靠缓存维持已被服务端明确拒绝的拍摄。

401/403在合法令牌恢复后仍失败将持久设置授权阻断并停止使用旧编号，直到完整有效配置恢复。网络超时不冒充撤权，允许合法未过期离线票据；用户主动关闭企业模式后不会自动恢复。既有拍摄队列及照片保留。

新客户端reserve请求追加 `capabilities:{hiddenWatermarkVersion:1}`；服务端可选票据字段为 `hiddenWatermark:{version:1,algorithm:"kwc-dwtdct-qim-v1",payload:"<64 lowercase hex>"}`。payload为不透明服务端认证数据，APK没有签名秘密。可见水印绘制完成后、JPEG95编码之前嵌入；上传追加 `hiddenWatermarkVersion=1,imageWidth,imageHeight`（实际最终JPEG尺寸），最终SHA在编码后计算。旧票据不包含该字段，继续旧行为。协议参数以兄弟后台 `docs/protocol/HIDDEN_WATERMARK_V1.md` 为准。

无设备主机检查：

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest -Pdebug.separateApp=true -Pdebug.applicationIdSuffix=.verification
KWC_HIDDEN_VECTOR_DIR="$PWD/docs/verification/architecture-2026-10-26" ./gradlew :app:testDebugUnitTest --rerun-tasks -Pdebug.separateApp=true -Pdebug.applicationIdSuffix=.verification
```

ImageIO只用于测试，主机样图不代表Android原生编码通过。当前24个主机测试通过；真机离线未执行的内容见 `docs/audit-2026-10-26/ANDROID_AUDIT.md`。连接设备后仅安装独立verification包，不触碰真实debug数据：`HiddenWatermarkBitmapTest` 无Activity/权限弹窗，输出样图与性能文件至verification应用externalFiles的`architecture-watermark/`；`EnterpriseAuthorizationContractTest` 需隔离后台fixture、`enterpriseFixture=true`、`enterpriseServer=http://127.0.0.1:8789`，不会启动相机。`EnterpriseIntegrationTest` 的旧公开校验断言只可配合固定测试验证码fixture，使用 `fixtureCaptcha=TEST5`；不处理真实验证码。

## 跨端SDK与真机验收（2026-10-26）

后台与APK的enterprise-sdk manifest必须一致，不能因资源重建而放宽客户端固定摘要。服务端check/build包含check:sdk；无业务语义变化的重构应保留已发布引擎字节，真实协议/引擎升级须协调客户端发布。K40补验见 `docs/verification/k40-completion-2026-10-26/README.md`，正式hidden-watermark能力仍有画质门禁。

## 企业 Logo

企业模板的可选logo字段随已校验配置包和拍摄快照保存。客户端声明logoVersion=1，先绘制原文字Scene，再按照片尺寸原生叠加有界PNG，最后执行既有隐藏水印/编码/摘要流程。位置、宽高比与不透明度与Web标准一致。无Logo旧配置保持兼容；不接受外链、脚本或任意SVG。协议见企业后台docs/WATERMARK_STANDARD.md。

### 绑定与本机同步

扫码确认后，设备登记、企业配置下载和校验成功才在手机提示绑定成功。企业服务卡片展示姓名、主部门、角色与账号有效期，时间按设备本地时区显示。账号名只用于登录。卡片内保留一行同步状态，避免同步时页面移动。

企业相机的项目入口显示当前项目和拍摄人。云图标优先展示异常数量，其次为待上传数量，全部完成后显示已上传数量。点击进入企业服务，可直接检查本机拍摄、上传、待传、异常计数，手动同步或展开最近 30 条记录。

### 断网、账号到期和解绑

设备登录无需定期上报。访问令牌最长 1 小时，客户端遇到 401 时自动轮换令牌并重试一次。刷新期限取账号与企业到期时间的较早者。撤销、改密、停用和解绑均不允许继续使用旧登录，离线时只能使用仍有效的已领编号。

企业设置默认离线授权 24 小时，每次预领 10 个编号，补传宽限期 30 天。当前选择可用的编号少于 3 个（批量小于 3 时以批量为准）时尝试联网补充。编号只能在签发后、拍摄截止时间前用于拍摄。截止时间受离线时长、账号及企业期限共同限制，不受访问令牌时长限制。新版编号从拍摄截止时间开始计算补传宽限期，已领编号按原 captureBefore 和 syncBefore 执行。

企业服务展示未同步照片的拍摄时间范围、数量和最早补传截止时间。存在未同步记录时点击解绑可查看风险，不能清除绑定。队列未清空时应避免清除应用数据或卸载。没有待传照片时也需联网完成服务端解绑。

账号自然到期后停止企业拍摄。联网同步时，新版队列可使用随编号下发的专用凭据补传到期前的照片。超过宽限期自动申请审批，管理员在控制台「补传审批」中批准后，24 小时内再次同步即可上传原文件。批准后超时可重新申请，拒绝后保留本地文件且不自动重提。设备撤销、账号停用、企业过期和资源授权失效仍会阻止上传。旧编号没有专用凭据，仍需有效登录。两端升级后，旧编号超过原补传期限也可以在原设备申请审批。

## 设备同步摘要

服务端配置声明 capabilities.syncReportVersion 为 1 时，EnterpriseRepository 在绑定成功及队列处理后按当前服务器、用户与设备过滤记录，SyncHealth 汇总未确认、被阻断、待审批、可重试失败数及时间窗口。附带配置版本、应用版本和剩余空间，经设备授权提交到 POST /api/client/sync-report。无能力声明、已知拒绝或仅补传凭据时跳过。摘要没有照片内容、路径或原始错误消息。报告失败不改变照片回执，也不延长授权。设备离线期间后台显示上次报告，不能实时观察新增照片。

主机测试见 SyncHealthTest。独立验证包的 EnterpriseIntegrationTest#syncReportFollowsRetryAndReceipt 使用隔离服务，模拟首次上传失败，检查后台摘要，再恢复真实上传并校验回执和队列归零。勿使用正式绑定运行此测试。

## 离线队列、索引与缓存回收

- 原子 JSON 日志仍是断电恢复和回退依据。enterprise-queue.db 是独立 Room v1 索引，不修改原照片库。启动时枚举文件，重新读取新增、变化和未完成日志。损坏日志保留并阻止解绑。不要清空队列解决索引问题。首次启动仍需扫描历史文件，队列特别大时应单独采集冷启动指标。
- stage 先固定私有 JPEG 与摘要，再写日志并更新索引。WorkManager 仅联网运行，重试按失败次数退避，人工同步可立即尝试。上传只处理未完成行，界面查询当前身份最近 30 条。未完成记录仍需在内存内汇总，尚未做万张断网积压测试。
- 编号、摘要及 syncAcknowledged 全部通过后才持久化确认。UploadCopies 只处理当前身份的已确认文件，校验本地照片记录、MediaStore 内容及私有文件两个摘要。不会删除相册、JSON 或照片记录。上传早于相册落库、历史日志缺少明确回执、相册遭编辑或不可读取时保留私有文件。用户可从企业服务再次尝试释放。历史记录不能仅凭 synced 补写确认。
- 回退先保留原始日志、相册与索引。旧客户端可继续读取 JSON，不依赖 Room 索引；已回收的私有副本不会重建。应用升级需保留原 applicationId 与签名。独立测试包不能替代正式升级。

## 企业版本提示

开发团队在企业服务端的 src/server/client/compatibility.ts 维护 Android 兼容区间，随服务端发布。企业管理员仅维护升级与降级链接，链接为空时提示联系管理员。即使 policy.version 未变，也需在获取配置时比较 policy.clientVersions。新领号必须上报 versionCode。客户端按 BuildConfig.VERSION_CODE 比较。企业拍摄页和企业设置展示方向及管理员指定的 HTTPS 链接。过低提示更新，过高提示降级。关闭提示不会解除拍摄限制。个人模式不弹窗，历史照片的回执、审批及补传仍遵循原规则。前台同步、拍摄前刷新或离线缓存均检查版本。没有成功收到新策略前，旧离线授权仍受原到期时间限制。

不自动安装或卸载应用。Android 拒绝安装旧版时保留待传数据，联系管理员提供兼容构建。后台与客户端需协调分发，旧客户端无法显示新版本弹窗。使用独立 verification 测试包执行 EnterpriseIntegrationTest#versionRulePreservesPendingUpload，禁止在正式绑定上执行。

## iPhone 离线和补传

iOS 使用相同的配置包、预领、补传和上传回执接口。依赖服务器时间和本次启动的单调时钟。重启后需重新联网校时。明确拒绝授权时持久阻断拍摄，只有完整有效的配置包能恢复授权。离线仅允许使用当前项目、模板摘要、配置版本和用户设备均匹配且尚在有效期内的已分配编号。

已拍照片使用单独的上传授权。超过补传时限时由服务端决定是否需要审批。待审批、失败或被拒的原片均保留，存在未完成记录时阻止解绑。iPhone 端的存储与后台限制见[跨平台说明](MULTIPLATFORM.md)。
