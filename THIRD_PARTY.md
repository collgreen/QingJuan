# 晴卷 · 第三方素材及依赖

[Apache-2.0](LICENSE) 适用于晴卷原创的应用代码、着色器和离线工具。下列素材与依赖保留各自的许可。

## 彩色胶片材料

Derived from [spektrafilm by Andrea Volpato](https://github.com/andreavolpato/spektrafilm). Licensed [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Modified by the Hikari / 晴卷 project.

- `tools/materials/*_srgb.npy`：离线测得的色块响应。
- `app/src/main/assets/` 下的 `paper.rgb`、`portra400.rgb`、`ultramax400.rgb`、`c200.rgb`、`gold200.rgb`、`ektar100.rgb`、`pro400h.rgb`、`velvia100.rgb`、`vision500t.rgb`：根据上述响应适配的手机印放表。
- 以上数据和衍生彩色表按 CC BY-SA 4.0 提供。[许可原文](app/src/main/assets/materials/SPEKTRAFILM_LICENSE.txt)和[修改说明](app/src/main/assets/materials/CHANGELOG.txt)也随应用分发，可在「更多设置 → 色彩来源与许可」查看。

色彩参照使用 JamesQiu2005 和贡献者的 [SpektraLab，版本 8c8a8802](https://github.com/JamesQiu2005/SpektraLab/tree/8c8a8802ad4a09e55e679a3f1262ceec449f8ba2)。桌面引擎和原始材料档案不包含在本仓库。胶片名称用于说明参照来源，不代表厂商认可或合作。

## 测试照片

[astronaut.png](app/src/androidTest/assets/astronaut.png) 为 NASA 的 Eileen Collins 肖像，取自 [scikit-image 的 astronaut 测试数据](https://scikit-image.org/docs/stable/api/skimage.data.html#skimage.data.astronaut)，公有领域。仅用于设备测试和说明渲染效果，不打包进相机应用。[对比图](docs/film-comparison.webp)使用这张图片转成 JPEG 后的输入，以及由晴卷 0.7.3 渲染的十张输出。照片中的人物和 NASA 均未参与项目背书。

## 工具与依赖

- [Gradle Wrapper](https://github.com/gradle/gradle/tree/v8.9.0) 保留 Gradle 的 Apache-2.0 许可，启动脚本和 JAR 内附有原始许可信息。
- 构建时解析的 Kotlin、AndroidX、[Google ML Kit 人脸检测](https://developers.google.com/ml-kit/vision/face-detection/android)及其传递依赖各自适用原许可和条款。ML Kit 的 SDK 与模型并非本项目原创开源代码。版本见 [app/build.gradle](app/build.gradle) 和 [build.gradle](build.gradle)。
