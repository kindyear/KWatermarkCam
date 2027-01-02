# KWatermarkCam 文档中心

[返回项目首页](../README.md)

## 功能与使用边界

- [功能清单与已知限制](FEATURES.md)
- [Android 与 iOS 的功能、平台差异和构建方法](MULTIPLATFORM.md)
- [双端页面对照与验证范围](verification/ios-parity.md)
- [企业绑定、拍摄授权与同步](ENTERPRISE.md)

## 开发与维护

| 工作 | 入口 |
| --- | --- |
| 搭建环境、调试与持续集成 | [开发指南](DEVELOPMENT.md) |
| 理解模块边界与数据流 | [架构说明](ARCHITECTURE.md) |
| 运行自动化测试与设备验证 | [测试指南](TESTING.md) |
| 签名、打包与发布 | [发布指南](RELEASING.md) · [发布说明](releases/) |
| 提交代码与报告问题 | [协作规范](../AGENTS.md) · [反馈问题](https://github.com/kindyear/KWatermarkCam/issues) |
| 使用与分发 | [许可说明](LICENSING.md) · [GPL-3.0](../LICENSE) · [附加许可](../LICENSE-EXCEPTION) · [第三方声明](../NOTICE) |

## 源码导航

- [Android 页面](../app/src/main/java/cn/kindyear/kwatermarkcam/feature)负责拍摄、预设、照片记录与设置交互。
- [Android 核心服务](../app/src/main/java/cn/kindyear/kwatermarkcam/core)负责相机、定位、照片存储和企业同步。
- [共享模块](../shared/src)包含两端共用的模板目录、授权规则、围栏判断和水印相关逻辑。
- [iOS 应用](../iosApp/Sources)包含取景、照片处理、系统权限、企业绑定与同步界面。
- 企业绘制资源按[内置清单](../app/src/main/assets/enterprise-sdk/manifest.json)校验。同步完成需要核对照片编号、文件摘要和服务端回执。
