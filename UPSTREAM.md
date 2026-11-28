# 上游与修改说明

上游项目：[Smart-AutoClicker / Klick'r](https://github.com/Nain57/Smart-AutoClicker)。上游代码保留 Kevin Buzeau、Nain57 及其他贡献者的版权与许可声明。

本项目是修改版本，不是上游官方发布。公开基线日期：2026-11-28。新增工作以 ZiDongHua contributors 的匿名维护身份提供；这不会取代已有文件的原作者归属。

## 主要修改

- 更名为 ZiDongHua，应用包名及源码命名空间前缀改为 com.xm.zidonghua，仅保留 F-Droid 变体。
- 将普通配置与录制结果统一到规则、条件和动作模型，完善录制、多指触摸、插入编辑与逐步调试。
- 增加场景执行轮数、全局等待与衔接检查、日历定时及相应诊断。
- 统一浅色界面、横竖屏布局和配置交互，精简历史功能入口。
- 改为离线内置/本地导入 OCR 模型，移除应用网络权限。
- 增加恢复入口、诊断导出和隐私检查，并完善授权、资源清理、执行和识别链路。
- 公开基线不附带开发历史、额外模型包、预编译原生依赖或私人运行资料；两种构建变体均使用固定版本原生依赖源码。

## 来源版本记录

早期本地整理没有保留可核实的上游起始 Git 提交号，因此不将某个当前上游提交虚构为派生起点。文件内既有版权、GPL-2.0-or-later / GPL-3.0-or-later 等许可说明保持其原有适用范围；项目整体按 GPL-3.0-or-later 发布。

OCR 转换工具的上游来源说明指向 PaddleOCR release/2.7；简体中文识别模型使用上游 recognition-models-1.0.0 发布包，该包 SHA-256 为 f926054e3cf3f7cd937ffd8a87058d9b257ee2feb4af9db67568e949cac5f205。内置文件逐项校验值见 documentation/third-party/bundled-models.json。

OpenCV 固定为 4.12.0，源码 ZIP SHA-256 为 fa3faf7581f1fa943c9e670cf57dd6ba1c5b4178f363a188a2c8bff1eb28b7e4；ncnn 固定为 20260113，源码 ZIP SHA-256 为 6aab0315442bd23b73e0c9246d868e6bbfa51676e7e4e00ec706bab474f34ed5。构建时下载并校验，不将下载源码或生成文件混入公开提交。
