# 晴卷 · QingJuan

一台打开就能拍的 Android 胶片相机。选一卷喜欢的颜色，拍照时只管构图和光线。取景、照片显影和人像补光都在手机上完成。

[下载 0.7.4 试拍版](https://github.com/collgreen/QingJuan/releases/tag/v0.7.4) · [加速下载 APK](https://gh-proxy.org/https://github.com/collgreen/QingJuan/releases/download/v0.7.4/QingJuan-0.7.4.apk) · [查看取景和相册](docs/album-073.png) · [参与讨论或反馈问题](https://github.com/collgreen/QingJuan/issues)

**Android 10+ · OpenGL ES 3.0 · Kotlin / Jetpack Compose / CameraX**

![同一张输入经过晴卷十款胶卷的实际输出](docs/film-comparison.webp)

同图对比来自 0.7.3 的 Android 成片渲染器，已关闭颗粒和自然润色。输入为 NASA 的 Eileen Collins 公开测试照片，来源见[素材说明](THIRD_PARTY.md)。

## 怎么拍

- **选卷**：点取景页上方的胶卷名，左右滑动切换。日常、Portra 400、UltraMax 400、富士 C200、Gold 200、Ektar 100、Pro 400H、Velvia 100、电影 500T 和银盐黑白共十款。可单独关闭颗粒。
- **拍人**：默认开启自然润色。根据每张脸的受光情况轻提阴影、校正局部偏色，保留皮肤纹理。可在「更多」里关闭。
- **对焦和曝光**：点画面测光对焦，双指缩放。点太阳图标调整 EV，点「归零」恢复自动测光基准。镜头和补偿范围取决于手机公开的相机能力。
- **回看**：快门或音量键拍一张，成片存入 `DCIM/Hikari`。左下角打开晴卷相册，按日期浏览，点开后可翻页、缩放和分享。0.7.3 起长按快门也只保存成片。

<details>
<summary>选卷、颗粒开关和横屏曝光界面</summary>

<img src="docs/rolls-071.png" alt="选卷" width="245"> <img src="docs/grain-071.png" alt="颗粒开关" width="245">

![横竖取景和曝光调整](docs/rotation-072.png)

</details>

## 应用内更新

从 0.7.3 或更早版本升级，请先手动覆盖安装 0.7.4。之后打开「更多 → 检查更新」即可查看 GitHub 发布的试拍版或正式版。检查成功后 24 小时内不重复自动检查。发现新版只在菜单上标一个小圆点，点「下载更新」才会下载。首次可能需要在系统设置中允许晴卷安装应用，返回后由 Android 确认安装。

版本列表和安装包来自 [GitHub Releases](https://github.com/collgreen/QingJuan/releases)，依次尝试 `gh-proxy.org`、`gh-proxy.com` 两个第三方加速域名以及 GitHub 直连。镜像可能有缓存或临时不可用。应用核对文件大小、SHA-256、包名、版本和本机签名；自行编译且签名不同的版本不会被官方试拍包覆盖。

<details>
<summary>维护者：如何发布下一版</summary>

1. 在 `app/build.gradle` 同时递增 `versionCode` 和 `versionName`，版本名使用三段数字（例如 `0.7.5`）。保留原签名密钥，密钥不要提交到 Git。
2. 运行 `./gradlew assembleTrial lintDebug`，核对安装包签名，在设备上完成验证。当前试拍系列用原发布机器的调试签名，重新生成密钥会中断升级链。
3. 发布 `v0.7.5` 这样的标签，在同一 GitHub Release 上传 `QingJuan-0.7.5.apk`，提供 SHA256SUMS.txt 供手动核对。应用读取 Releases API 的 `digest`，忽略草稿、无效资源和不规范版本名。在最近十个发布中选择版本号最高的有效包。

</details>

## 胶片效果怎么做

手机相机交付的 JPEG 已经经过设备处理。晴卷把它映射到模拟负片的三层密度，再按所选胶卷进行印放或扫描。离线生成的两张 3D 查找表负责颜色响应，运行时的着色器还会根据邻近像素计算光晕、层间作用和随密度变化的颗粒。预览和成片使用同一个着色器，成片分块渲染，边缘保留重叠区。

八款彩色胶卷的参照来自 [SpektraLab](https://github.com/JamesQiu2005/SpektraLab) 离线渲染的 17³ 色块。晴卷针对手机 JPEG 调整明暗两端和肤色响应。这里是移动端近似，应用内没有嵌入 SpektraLab 桌面引擎。[独立色块测量](docs/GT8Pro-0.7.1-color.csv)记录了 1,024 个额外色块与参考引擎的平均绝对通道误差，单位为 0–255 码值，并非实拍胶片的还原率。

| 想改什么 | 从哪里开始 |
| --- | --- |
| 取景、拍照、镜头 | [MainActivity.kt](app/src/main/java/studio/hikari/camera/MainActivity.kt) · [Lens.kt](app/src/main/java/studio/hikari/camera/Lens.kt) |
| 胶卷和色彩 | [FilmStock.kt](app/src/main/java/studio/hikari/camera/FilmStock.kt) · [bake.py](tools/bake.py) |
| 颗粒、光晕、分块渲染 | [print.frag](app/src/main/assets/print.frag) · [Printer.kt](app/src/main/java/studio/hikari/camera/Printer.kt) |
| 自然润色 | [PortraitMeter.kt](app/src/main/java/studio/hikari/camera/PortraitMeter.kt) · [Portraits.kt](app/src/main/java/studio/hikari/camera/Portraits.kt) |
| 照片保存与相册 | [PhotoStore.kt](app/src/main/java/studio/hikari/camera/PhotoStore.kt) · [PhotoLibrary.kt](app/src/main/java/studio/hikari/camera/PhotoLibrary.kt) |

## 从源码构建

用 Android Studio 打开仓库根目录，安装 Android SDK 35，使用 JDK 17 或 21。首次构建需要联网下载 Gradle 和依赖。色彩表已随源码提供，构建应用无需 Python、私人样片或桌面渲染引擎。

```sh
git clone https://github.com/collgreen/QingJuan.git
cd QingJuan
./gradlew assembleDebug lintDebug
```

Windows PowerShell 可运行 `.\gradlew.bat assembleDebug lintDebug`，并提前设置 `JAVA_HOME` 和 `ANDROID_HOME`。APK 在 `app/build/outputs/apk/debug/app-debug.apk`。连接测试机或启动支持 OpenGL ES 3.0 的模拟器后，运行 `./gradlew connectedDebugAndroidTest`（Windows 使用 `.\gradlew.bat`）。`assembleTrial` 生成使用本机调试签名的压缩试拍包，自行构建的签名通常与发布包不同。

只有调整颜色模型时才需要运行以下命令。`bake.py` 会重写 `app/src/main/assets` 下的渲染表；只想验证现有表可跳过这一步。

```sh
python -m pip install numpy scipy Pillow
python tools/bake.py
python tools/check_print.py
```

[离线测色脚本](tools/spektra_reference.py)仅在重新采样参考引擎时使用。`replay.py` 和 `benchmark.py` 是历史对照工具，需自行提供旧版双存样片或基准 APK。常规测试不需要这些文件。

## 隐私与许可

应用无需登录或全相册读取权限。0.7.4 起增加联网和请求安装应用权限，用于检查与下载新版本。更新请求仅访问公开发布信息与安装包，不发送照片、相册内容或人脸数据。人脸检测使用随应用打包的 Google ML Kit 模型。反馈问题时附上机型、Android 版本、胶卷和复现步骤即可。

晴卷原创代码采用 [Apache License 2.0](LICENSE)。彩色胶片参考数据及其衍生印放表基于 Andrea Volpato 的 [spektrafilm](https://github.com/andreavolpato/spektrafilm)，由晴卷项目修改，采用 [CC BY-SA 4.0](app/src/main/assets/materials/SPEKTRAFILM_LICENSE.txt)。详见[变更记录](app/src/main/assets/materials/CHANGELOG.txt)与[第三方说明](THIRD_PARTY.md)。
