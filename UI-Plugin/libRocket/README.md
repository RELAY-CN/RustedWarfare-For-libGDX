# 原版 libRocket 插件

[插件总览](../README.md) · [桌面宿主](../../Desktop/README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![原版 libRocket 文档经插件界面接入桌面宿主](../../docs/images/architecture.svg)

桌面和 Android 均使用 `uiId=librocket`。桌面端使用原版 `com.LibRocket` JNI、原文档、原字体和原生更新/渲染生命周期，通过 libGDX 提交三角形、纹理和输入。桌面构建指定 `-PoriginalDir=<原版目录>`，引擎和 Core 仅作 compileOnly。

桌面发行 JAR 包含 Windows x86/x64 和 Linux x64 的 `rocketConnector`、libRocket 及 FreeType，宿主按当前 JVM 架构解包并加载。Windows x64 FreeType 静态链接 C 运行库。

主菜单、单人地图列表和设置页使用 Framework `OriginalGameScripts`，通过强类型 `GameCommand` 提交地图启动与设置。动态属性、标题阴影副本和中文字体类在 DOM 载入后处理。纹理支持原版 `nocolor:`、`alpha(...)`、`lazy:` 和 `thumbnail:` 文件前缀，图片当前同步加载。

## 多人游戏

在大厅填入玩家名，选择「创建房间」设置密码和模组，或通过「直接加入」输入地址、端口和密码。在房间中按 Enter 发送聊天，按 Esc 确认离开。房主可选地图和调整规则，房间就绪后可开始游戏。

桌面 libRocket 和 RmlUi 共用 [OriginalMultiplayer](../../Core/src/main/kotlin/kim/der/relaycn/rwgdx/ui/OriginalMultiplayer.kt) 处理目录、房间和聊天。libRocket JNI 按文件路径加载页面，插件将大厅、房间和关联样式写入临时目录，纹理仍从安装目录读取。关闭插件时释放临时页面。

大厅与房间按原版页面声明的最小尺寸等比缩放，鼠标点击与拖动使用同一比例。Windows x64 已用 Mesa 软件渲染在 640×480 至 1600×900 的四种窗口中检查点击，并用两个进程通过原版 TCP 进入密码房、发送中文聊天、开局和退回菜单。模组、存档管理、`unit:` 实时单位预览与硬件 GPU 显示仍待逐项核对。

## 构建与安装

按构建指南准备原版 `game-lib.jar`、CMake 和 C 工具链，再从仓库根目录运行。Windows 需 x64 MSVC 开发环境和 Ninja。运行时使用游戏安装目录中的原版文档、翻译与字体。

```shell
gradle :UI-Plugin:libRocket:build :UI-Plugin:libRocket:bundleDesktop "-PoriginalDir=/games/Rusted Warfare"
```

产物为 `UI-Plugin/libRocket/build/libs/libRocket.jar`。插件直接读取游戏安装目录的 `assets/gui/`、`assets/translations/`、`res/drawable/` 和 `font/`，与引擎共用同一份原版资源。

通过桌面启动页导入 JAR，或放入游戏 JAR 同级 `plugins/`，以 `-Drw.ui=librocket` 选择。入口为 `LibRocketPlugin`，界面实现在 `src/main/kotlin/kim/der/relaycn/rwgdx/librocket/LibRocketGameUi.kt`。

## Android 插件

从 `android.zip` 中取出 `plugins/libRocket.apk`。在游戏启动页导入 APK，或先安装插件应用，再点「配置已安装插件」。选择 `librocket` 后启动游戏。

Android 使用独立入口 [AndroidLibRocketPlugin](src/android/kotlin/kim/der/relaycn/rwgdx/librocket/AndroidLibRocketPlugin.kt)。[原生构建](Native/CMakeLists.txt)将 libRocket Core、Controls 和 FreeType 静态链接进 `librw_librocket.so`。APK 支持 `armeabi-v7a`、`arm64-v8a`、`x86` 和 `x86_64`。菜单与 RmlUi 共用[移动文档](../../RmlUi/src/main/resources/rw-mobile/)和触摸处理，宿主提供游戏图片与字体。

按[构建指南](../../docs/build.md#android)准备 SDK、NDK、CMake 和 Ninja，在仓库根目录执行。

```shell
gradle :UI-Plugin:libRocket:alignApk -PandroidSdk=/opt/android-sdk -PandroidNdk=/opt/android-ndk-r28c
```

待签名包为 `UI-Plugin/libRocket/build/outputs/libRocket-unsigned.apk`。配置发行签名后运行 `:UI-Plugin:libRocket:bundleRelease` 生成同目录的 `libRocket.apk`。

在桌面上检查移动菜单时，可用本机工具链、JDK 头文件和相同的原生源码生成测试库，再用原版素材执行触控、设置、选图和上下文重建测试。Linux x64 示例使用以下命令。

```shell
cmake -S UI-Plugin/libRocket/Native -B UI-Plugin/libRocket/build/mobile-smoke -DRW_MOBILE_ROCKET=ON -DCMAKE_BUILD_TYPE=Release
cmake --build UI-Plugin/libRocket/build/mobile-smoke --target rw_librocket
gradle :UI-Plugin:RmlUi-libRocket:verifyMobileRocket "-PoriginalDir=/games/Rusted Warfare" -PmobileRocketLibrary=UI-Plugin/libRocket/build/mobile-smoke/librw_librocket.so
```
