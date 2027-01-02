<div align="center">

<img src="docs/assets/app-icon.svg" width="84" alt="KWatermarkCam 应用图标">

# KWatermarkCam

**为现场照片标注时间、地点和工作内容。**

[下载安装](#下载安装) · [界面预览](#界面预览) · [使用方法](#使用方法)

</div>

KWatermarkCam 是一款适用于 Android 和 iPhone 的水印相机。拍摄前就能看到照片上的文字和位置。个人使用无需登录，团队可以按项目统一水印，并把照片同步到企业后台。

## 下载安装

| 平台 | 系统要求 | 下载与安装 |
| --- | --- | --- |
| Android | Android 10 及以上 | [下载 APK](https://github.com/kindyear/KWatermarkCam/releases/download/v0.5.0/KWatermarkCam-v0.5.0.apk)，在手机上打开安装 |
| iPhone | iOS 17 及以上 | [下载未签名 IPA](https://github.com/kindyear/KWatermarkCam/releases/download/v0.5.0/KWatermarkCam-v0.5.0-iOS-unsigned.ipa)，需自行签名后安装 |

[查看全部版本](https://github.com/kindyear/KWatermarkCam/releases) · 企业用户请优先使用管理员提供的兼容版本。更换安装包前，先确认待同步照片已上传，避免卸载时丢失本机记录。

## 界面预览

### Android

| 拍摄与实时预览 | 选择水印模板 | 编辑水印 |
| :---: | :---: | :---: |
| ![Android 拍摄画面](docs/assets/screenshots/camera-064a359a.png) | ![Android 模板库](docs/assets/screenshots/templates-6c063bb5.png) | ![Android 水印编辑页](docs/assets/screenshots/editor-ef5b41cb.png) |

### iPhone

| 拍摄与实时预览 | 照片记录 | 编辑照片 |
| :---: | :---: | :---: |
| ![iPhone 拍摄画面](docs/assets/ios/camera.jpg) | ![iPhone 照片记录](docs/assets/ios/gallery.jpg) | ![iPhone 照片编辑页](docs/assets/ios/photo-editor.jpg) |

<details>
<summary>更多截图 · 内容预设、地点设置与企业服务</summary>

| 内容预设 | 水印与位置 | 企业服务 |
| :---: | :---: | :---: |
| ![Android 预设菜单](docs/assets/screenshots/presets-fc544502.png) | ![iPhone 地点设置](docs/assets/ios/location.jpg) | ![iPhone 企业绑定](docs/assets/ios/enterprise.jpg) |

</details>

截图来自模拟器，画面、地点和项目信息均为示例。

## 主要功能

- **现场拍摄**　支持横竖屏、前后镜头切换、点按对焦、双指缩放、闪光灯，以及 4:3 和 16:9 画幅。
- **水印模板**　提供工程项目、考勤打卡、设备巡检、工作记录、旅行纪实、房屋验收、安全巡查、物流签收和生活日常九种样式。
- **时间与地点**　自动记录拍摄时间。地点可显示附近名称或经纬度，也可以手动填写。
- **内容预设**　按需显示姓名、项目、备注等内容，每套预设最多添加 12 个自定义字段。常用预设可以复制、置顶或分文件夹整理。
- **照片记录**　按日期浏览照片，放大查看细节，裁剪、旋转或调整画面，保存副本并分享。
- **企业协作**　按账号授权选择项目和企业水印，应用项目拍摄范围限制，查看照片同步进度和异常记录。

## 使用方法

### 拍摄第一张照片

1. 首次打开时允许访问相机。个人模式下，如果不想使用定位，可以跳过授权并手填地点。
2. 在拍摄页打开「模板」，选中合适的样式。进入「编辑水印」，填写内容并隐藏不需要的字段。
3. 在取景画面中确认水印，按下快门。个人照片保存在手机相册，点击拍摄页的最近照片即可查看。

### 为不同项目保存预设

「模板」决定水印的样式，「预设」保存填好的内容。比如巡检两个工地时，可以用同一套工程模板，分别保存两套项目名称、负责人和地址。到达现场后切换预设，核对信息即可拍摄。

### 查看和分享照片

点击拍摄页的最近照片，左右滑动切换照片，双指放大查看细节。编辑个人照片后选择保存副本，原图会保留。点击分享按钮即可发送给同事或朋友。

### 绑定企业并同步照片

1. 在「设置」中打开「企业服务」，扫描管理员提供的绑定码，核对企业地址后确认。也可以使用企业地址和账号登录。
2. 授予定位权限，选择项目和可用的企业水印。项目设置了电子围栏时，需要在指定范围内拍摄。
3. 断网时，离线授权仍有效且有可用拍摄编号即可继续拍摄。恢复联网后，打开「企业服务」查看同步进度，确认待同步数量归零再解绑或换机。

个人照片不会自动上传至企业。企业照片按企业规则同步，删除手机相册中的副本不会删除云端记录。分享前请检查照片上可见的姓名、地点和项目信息。

---

[文档中心](docs/README.md)
