<div align="center">

<img src="docs/assets/app-icon.svg" width="88" alt="KWatermarkCam">

# KWatermarkCam

**拍下来，也记下来。**

给照片加上时间、地点与你的记录。
工程现场、工作进度，或旅途中的一刻，都能用一张照片说明白。

[**下载 Android 安装包**](https://github.com/kindyear/KWatermarkCam/releases) · [反馈问题](https://github.com/kindyear/KWatermarkCam/issues)

Android 10 及以上 · 离线模式无需账号 · 支持企业服务

[iPhone 开发版 · 个人拍摄、企业绑定与同步 · 共享模块构建说明](docs/MULTIPLATFORM.md)

</div>

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/screenshots/camera-064a359a.png" width="248" alt="个人拍摄页的工程水印与快门"><br><b>实时取景</b></td>
    <td align="center" width="33%"><img src="docs/assets/screenshots/templates-6c063bb5.png" width="248" alt="按场景浏览模板示例"><br><b>水印模板</b></td>
    <td align="center" width="33%"><img src="docs/assets/screenshots/editor-ef5b41cb.png" width="248" alt="预览水印并切换字段显示"><br><b>编辑水印</b></td>
  </tr>
</table>

以上及下方截图来自当前 Android 调试构建，使用模拟器虚拟场景、模拟定位和示例企业数据。

<details>
<summary>查看预设、自定义字段与设置</summary>

| 内容预设 | 自定义字段 | 设置 | 水印与位置 |
| --- | --- | --- | --- |
| ![预设操作菜单](docs/assets/screenshots/presets-fc544502.png) | ![添加区域字段](docs/assets/screenshots/custom-fields-9a9601db.png) | ![个人与企业模式切换](docs/assets/screenshots/settings-0f098a30.png) | ![手填地点与自动定位选项](docs/assets/screenshots/location-9ee2c87a.png) |

</details>

## 选择拍摄模式

| | 个人模式 | 企业模式 |
| --- | --- | --- |
| 开始使用 | 安装后即可拍摄，无需账号 | 联网绑定企业，授予定位权限，下载项目与水印 |
| 水印 | 内置模板、自定义字段和本机预设 | 管理员发布模板，成员填写允许修改的字段 |
| 离线拍摄 | 可离线拍摄，地点可手填 | 需有效的离线授权、可用编号，并满足项目拍摄规则 |
| 照片去向 | 系统相册，不自动上传 | 原片进入应用私有队列，联网后同步至企业后台 |
| 版本选择 | 可自行升级 | 按企业服务端支持的客户端版本使用 |

## 开始拍摄

1. 从 [Releases](https://github.com/kindyear/KWatermarkCam/releases) 下载 **APK** 并安装。首次打开时授予相机权限。个人模式可以跳过定位。
2. 在拍摄页选择「模板」，打开「编辑水印」填写内容。常用信息可以保存为「预设」，下次直接切换。
3. 确认取景画面和水印后按下快门。个人照片保存到系统相册的 `Pictures/WatermarkCamera`，点击最近照片即可查看。

企业用户请先向管理员领取与后台兼容的安装包和绑定码。公开发行包的功能可能与主分支不同。

## 一张照片，带上完整记录

| 拍得方便 | 记得清楚 |
| :--- | :--- |
| 前后镜头切换、点击对焦、双指缩放 | 拍摄时自动加入时间，自动地点可选附近名称或经纬度，也能手填地点 |
| 水印实时预览，拍前就能看到效果 | 工程名称、人员、备注等内容按需编辑；还可添加自己的字段 |
| 拍完自动保存到手机相册 | 多套内容预设随时切换，不用反复输入 |
| 在「设置 → 外观与主题」选择明暗模式、六种主题色或系统动态取色 | 用文件夹整理不同项目，常用预设可以置顶 |

个人离线模式无需登录，照片和预设保存在手机上，不自动上传。启用企业服务后，照片按企业策略联网同步。

## 九种样式，照顾不同场景

| 样式 | 适合这样用 |
| :--- | :--- |
| **工程项目** | 记录项目、施工单位、监理/设计/建设公司与现场情况 |
| **考勤打卡** | 突出时间，记录姓名、团队和到场地点 |
| **设备巡检** | 记录设备名称、检查结果和巡检人员 |
| **工作记录** | 留下任务、团队与工作进度 |
| **旅行纪实** | 用轻盈的文字记录目的地和沿途见闻 |
| **房屋验收** | 留下房间、验收结果和交付情况 |
| **安全巡查** | 用醒目记录标注检查区域与安全情况 |
| **物流签收** | 记录物品、签收人员和配送结果 |
| **生活日常** | 简洁地留下时间、地点与日常心情 |

每种模板的预设都能添加自定义字段，例如验收编号、天气、作业区域；名称、内容、显示与顺序独立保存。每套最多 12 个自定义字段，兼顾记录需要与照片可读性。

**模板决定样式，预设保存内容。** 一个模板可以保存多套预设；预设也能按文件夹整理。水印不会额外打印模板名称。

## 连接企业服务

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/screenshots/picker-40a96e4d.png" width="248" alt="查看项目水印预览和可填写字段"><br><b>企业水印</b></td>
    <td align="center" width="33%"><img src="docs/assets/screenshots/enterprise-975abe8b.png" width="248" alt="企业相机显示当前项目和同步状态"><br><b>项目拍摄</b></td>
    <td align="center" width="33%"><img src="docs/assets/screenshots/sync-6f6879f9.png" width="248" alt="两张示例照片均已上传"><br><b>照片同步</b></td>
  </tr>
</table>

1. 在设置中选择企业模式，扫描管理员提供的绑定二维码，确认企业地址。也可以使用企业提供的 HTTPS 地址、账号和密码登录。
2. 保持联网，等待项目、模板和绘制资源同步完成。选择有权限的项目和企业水印，填写必填字段。启用电子围栏的项目需要在指定范围内拍摄。
3. 在企业服务页查看同步进度和异常原因。调整项目或模板授权后，客户端联网刷新，无需重新绑定。

**现场没有网络时**，可在已分配的授权时间和编号额度内继续拍摄。设备重启后需要联网校准时间。已拍照片会在联网后重试上传，超过补传宽限期可由管理员审批。仍有待传照片时，应用会保留绑定。请勿卸载或清除应用数据。

**遇到版本提示时**，按提示打开企业提供的升级或降级链接。若系统拒绝降级，请联系管理员获取兼容安装方案。版本限制不影响已拍照片补传。退出企业模式后，新拍的个人照片不会进入企业队列。

详见 [企业模式与同步说明](docs/ENTERPRISE.md)。

## 照片也能好好整理

点击拍摄页的最近照片，直接打开大图。左右滑动看前后照片，双指缩放或双击查看细节；返回后按日期浏览照片，点右上角的日历跳到指定日期。这里展示本应用保存的照片，不读取整个手机相册。

想简单调整个人照片？旋转、水平翻转、按比例居中裁剪、黑白滤镜、亮度与对比度都能预览效果。**保存为新副本，原图保留**。分享按钮使用手机系统分享面板，方便交给你常用的应用。

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/screenshots/detail-a0d721ff.png" width="248" alt="大图查看与分享入口"><br><b>查看原片</b></td>
    <td align="center" width="33%"><img src="docs/assets/screenshots/photo-editor-0f0f7568.png" width="248" alt="选择裁剪比例及旋转方向"><br><b>裁剪与旋转</b></td>
    <td align="center" width="33%"><img src="docs/assets/screenshots/adjust-bf6b47db.png" width="248" alt="调节照片亮度和对比度"><br><b>亮度与对比度</b></td>
  </tr>
</table>

<details>
<summary>查看照片记录页</summary>

<img src="docs/assets/screenshots/gallery-1971de1e.png" width="280" alt="照片记录中的日期分组和管理入口">

</details>

## 权限与数据

- 相机用于取景、拍摄和扫码。应用不申请后台定位，也不需要读取整个系统相册。
- 个人模式支持手填地点、附近名称和经纬度。附近名称可能使用系统网络服务。分享前请检查照片上可见的地点、姓名与项目资料。
- 个人预设和设置保存在本机。企业原片独立于系统相册副本，删除相册副本不能撤回已同步的照片。

## 开发与架构

使用 JDK 21、Android SDK 37 和仓库内的 Gradle Wrapper。在仓库根目录运行：

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
python3 scripts/check_architecture.py
```

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。调试版与正式版签名可能不同，请勿卸载已有企业绑定的应用来安装测试包。

| 模块 | 职责 |
| --- | --- |
| [feature](app/src/main/java/cn/kindyear/kwatermarkcam/feature) | Compose 页面与 ViewModel，组织拍摄、预设、照片记录和设置 |
| [core](app/src/main/java/cn/kindyear/kwatermarkcam/core) | CameraX、定位、水印绘制、Room、DataStore 与照片存储 |
| [core/enterprise](app/src/main/java/cn/kindyear/kwatermarkcam/core/enterprise) | 企业身份、配置校验、拍摄授权、WorkManager 补传和回执 |
| [domain](app/src/main/java/cn/kindyear/kwatermarkcam/domain) | 模板、预设和拍摄数据模型 |

企业绘制引擎和字体由服务端分发，客户端按 APK 内置的[资源清单](app/src/main/assets/enterprise-sdk/manifest.json)校验。只有照片编号、文件摘要和服务端回执一致，队列才标记为已同步。

[开发指南](docs/DEVELOPMENT.md) · [架构说明](docs/ARCHITECTURE.md) · [测试指南](docs/TESTING.md) · [贡献约定](AGENTS.md) · [提交反馈](https://github.com/kindyear/KWatermarkCam/issues)

## 许可证

项目采用 [GNU GPL-3.0](LICENSE)。欢迎商业或非商业使用；分发应用或修改版时，需要按 GPL 提供对应源码并保留相同许可。单纯使用或私下修改不要求公开源码。第三方组件保留各自的许可；现有 Google 定位 SDK 的有限链接许可见 [附加许可](LICENSE-EXCEPTION)。详见 [许可说明](docs/LICENSING.md)。

---

<div align="center">

由 **KINDYEAR** 维护，**ChatGPT + Codex** 协作开发。

![由 ChatGPT + Codex 协作开发](docs/assets/chatgpt-codex.svg)

</div>
