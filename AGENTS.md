# KWatermarkCam Android 开发规范

## 范围与数据安全

这是 Kotlin/Compose/CameraX 客户端。企业后台位于兄弟仓库 `KWatermarkCam-Enterprise`。保留现有未提交改动、Room记录、照片日志、企业绑定、签名与本地凭据；不能靠清空数据完成迁移。正常开发不执行发布、推送、设备重置或权限安全绕过。

## 架构边界

- `feature/` 负责 Compose 页面、交互及 ViewModel 编排；跨页面共享 UI 优先放 `core/designsystem`。
- `core/enterprise` 的 Repository 编排身份、配置、拍摄授权与上传；可测试的授权状态机、目录过滤和格式协议使用无 Android 依赖的独立类。禁止把 HTTP 或文件写入直接放入 Compose。
- 后台 `npm run check:sdk` 校验服务端资源与APK固定摘要；资源重建必须确认字节兼容，禁止放宽下载摘要校验修复SDK不一致。
- 共享水印绘制模板/资源遵循服务端协议，模板是数据；不可执行管理员提供的任意脚本。内置模板保持独立。
- JSON API 只在边界解析，逐步映射类型，不用散落的字符串字段重复实现服务端 RBAC。

## 权限与离线契约

- 服务端是企业、部门、项目、水印使用授权的最终权威。客户端只显示服务端下发且符合当前项目的有效资源；文件夹不授予使用权。
- 所有授权修改由后台提升 policy.version，客户端处理 X-KWC-Config-Version 并原子替换已校验配置包。
- 网络不可用允许继续使用未过期的服务端离线分配；明确401/403在尝试合法令牌刷新后必须持久阻断旧票据，不能因下一次离线而自动恢复。
- 只有完整有效配置包能解除已知拒绝；用户主动退出后不可自动重新启用。设备重启先联网校准可信时间。
- 待同步照片不得因权限变化或解绑失败被丢弃。上传确认需校验编号、SHA256和syncAcknowledged，重试不重新绘制/压缩。

## 编码、数据与接口

- 新字段采用追加式版本兼容，缺失部门/目录的旧服务端保持既有行为；正式协议需同步后台契约文档与测试。
- 拍摄日志与队列采用原子写入；最终文件摘要在所有可见/隐藏水印和JPEG编码之后计算。新算法必须通过跨端固定向量、压缩/变换样本矩阵和性能验证才能宣称可用。
- 不把数字水印、GPS、AI或编号匹配单独称为现场真实性证明；无法提取为无法判断，不是伪造。
- 不硬编码业务凭据。发布版企业服务使用HTTPS；调试HTTP限已有开发白名单规则。

## 验证门禁

按变更运行 `:app:compileDebugKotlin` 和 `:app:testDebugUnitTest`；涉及设备/Compose行为再运行相应instrumentation。默认不重复运行无关测试。不能删除有效断言来修构建。

真机测试使用 `-Pdebug.separateApp=true -Pdebug.applicationIdSuffix=.verification` 独立包，禁止在用户 `.debug` 绑定上跑fixture激活/清库测试。优先主机单元测试、真实隔离MySQL/接口与无需Activity的instrumentation。ADB使用系统支持的正常安装/授权流程；遇到需人工系统确认不反复触发，记录未验证项并继续独立任务。

每个功能说明修改内容、运行命令、真实通过数量以及未执行/阻塞内容。不能把模拟服务测试称为真实后台/真机端到端通过；不能把某台K40结果外推到所有设备。

## README scope

The root README describes current features, architecture, setup and usage only. Keep version history, dated implementation notes, local workspace/database counts, test transcripts and acceptance reports in dedicated docs or releases; link to them instead of appending them to README.

## 维护门禁

新增功能先读 docs/ARCHITECTURE.md 与 docs/ENTERPRISE.md。运行 python3 scripts/check_architecture.py，保持 domain 纯净、core/data 不反向引用 feature。Room 变更需保留导出 schema 和迁移测试。企业队列日志是恢复依据，索引允许重建。仅凭 synced 禁止清理文件，上传回执与相册、私有副本摘要均须有效。
