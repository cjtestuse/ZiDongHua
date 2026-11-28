# 第三方声明

ZiDongHua 整体按 GPL-3.0-or-later 发布。以下组件继续遵循各自许可证；本文件不将第三方材料重新许可为 GPL，也不限制已有许可授予的权利。

| 组件 | 来源与许可 |
| --- | --- |
| Smart-AutoClicker / Klick'r 派生代码 | https://github.com/Nain57/Smart-AutoClicker；保留原作者及文件许可，项目整体 GPL-3.0-or-later |
| OpenCV 4.12.0 | https://github.com/opencv/opencv/tree/4.12.0；Apache-2.0，原生依赖由完整源码构建 |
| ncnn 20260113 | https://github.com/Tencent/ncnn/tree/20260113；BSD-3-Clause，许可证文件还包含相关第三方声明 |
| OCR 模型、字典与转换来源 | https://github.com/PaddlePaddle/PaddleOCR/tree/release/2.7；Apache-2.0；NCNN 格式文件沿用 Smart-AutoClicker 的内置文件和模型发布包 |
| Shizuku API / provider / shared / aidl 13.1.5 | https://github.com/RikkaApps/Shizuku-API；MIT，Copyright (c) 2021 RikkaW。本应用不分发 Shizuku 服务端 |
| AndroidX、Material Components、Dagger/Hilt、Kotlin、协程、序列化、Okio 及其他 JVM 运行依赖 | 具体组件、版本、POM 许可来源和 SPDX 标识见 documentation/third-party/runtime-components.json；主要为 Apache-2.0 |
| AndroidX DataStore 重打包 protobuf | BSD-3-Clause；保留 Google 的 protobuf 许可声明 |
| Roboto / Noto Sans SC | SIL Open Font License 1.1，保留随字体附带的版权、保留字体名称及许可 |
| Gradle Wrapper（仅构建工具） | https://github.com/gradle/gradle；Apache-2.0，保留启动脚本中的原作者声明 |
| 应用图标中的 Android 机器人元素 | Google；组合修改，CC-BY-3.0；署名和商标声明见 android-robot-NOTICE.txt |
| Material Symbols | Apache-2.0，Copyright Google；图标路径转换为 Android vector |

完整许可文本位于 documentation/third-party。来源和改动细节另见该目录的 fonts.md、material-symbols.md；内置模型文件与散列见 bundled-models.json。已解析的 115 个 Release 运行依赖包含传递依赖和平台描述文件；未将测试依赖声明为应用运行组件。

内置模型仅承担本地识别，没有把模型训练数据作为本应用的一部分发布，也不声称本项目重新训练了这些权重。额外语言模型 ZIP 不包含在本源码仓库，用户可自行从上游获取兼容模型后通过设置导入。

构建会从本文件、运行依赖清单、根 LICENSE 及本目录的许可全文生成离线“开源许可”内容。生成文件位于 build 目录，不提交重复副本。SDK、JDK、Gradle 以及开发测试工具按各自许可获取；Maven 组件自身附带的许可证和 NOTICE 仍需保留。

第三方项目名称仅用于准确说明来源，不代表第三方对本项目的背书。
