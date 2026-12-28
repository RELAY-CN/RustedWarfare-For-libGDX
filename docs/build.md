# 构建与运行

以下命令从本仓库根目录运行。LWJGL3 技术探索采用独立的打包任务。[LWJGL3 构建与补丁](../Desktop-LwJGL3/docs/build.md)

## 环境与框架依赖

构建使用 JDK 25、Gradle 9.2.1 和 Kotlin DSL。`buildSrc` 统一 Framework 与 libGDX 依赖版本，各模块在自己的 `build.gradle.kts` 中定义构建任务。`Desktop` 的编译目标为 Java 17，`Core`、`Android` 和 `RmlUi` 为 Java 8。依赖包括 libGDX 1.13.1，以及 Framework 的 `API`、`API-Desktop-Hook`、`API-Desktop-Tools`、`API-Mobile-Hook`。

以下示例使用 Maven Local。先在 ASM-Framework 仓库运行 `gradle publishToMavenLocal -PreleaseVersion=local -PunsignedLocal`，再在 Framework-Api 仓库运行以下命令。

```shell
gradle build publishToMavenLocal -PasmLocal
```

在本仓库使用 `-PframeworkLocal` 读取本地发布包。省略该参数时，从 JitPack 解析`buildSrc/src/main/kotlin/BuildDependencies.kt` 固定的 Framework 修订。

## Desktop

准备完整的 1.15 原版游戏目录，包括 `game-lib.jar`、`libs/android.jar`、`libs/android-platform-lib.jar` 和运行素材。以下命令分别编译源码和打包。

```shell
gradle :Core:compileKotlin :Desktop:compileKotlin -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
gradle :Desktop:bundleGame -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

`bundleGame` 调用 Framework 的 `HostedGameCli`，输出 `Desktop/build/dist/game-lib.jar`。用产物替换游戏目录副本里的 `game-lib.jar`，再用 Java 17 或更高版本从该目录启动。地图、字体和音频仍从游戏目录读取。

只部署到 Windows x64 时，可从通用包派生单平台包。产物是 `Desktop/build/dist/game-lib-windows-x64.jar`，使用 64 位 Java 启动，插件仍放在 JAR 同级的 `plugins/` 中。

```shell
gradle :Desktop:bundleWindowsX64 -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

发布工作流还生成 `game-all.jar`，嵌套五个独立主题插件，包含 Windows x86/x64、Linux x64/ARM32/ARM64、macOS x64/ARM64 的 RmlUi JNI。宿主按 JVM 平台选库，外置同 ID 插件可以覆盖内嵌版本。

```shell
java -jar game-lib.jar
```

macOS 启动时加 `-XstartOnFirstThread`，例如 `java -XstartOnFirstThread -jar game-all.jar`。

源码入口是 `DesktopLauncher`，窗口由 `Lwjgl3Application` 创建。

## 选择界面

桌面 JNI 库可在仓库根目录通过现有任务构建，需先准备 CMake 3.24 或更新版本与本机 C/C++ 工具链：

```shell
gradle :RmlUi:buildNative
```

构建目录为 `RmlUi/build/native/`，动态库位置随 CMake 生成器与平台变化；将实际产物路径传给下面的 `rw.rmlui.library`。

五个插件从 `UI-Plugin/` 分别构建，游戏 JAR 同级 `plugins/` 保存选用的插件 JAR。默认选择 `rmlui`；其他 ID 为 `librocket`、`material`、`hig`、`fluent`。缺少默认插件时，同一个 libGDX 窗口显示安装和选择页，支持拖入 JAR、粘贴路径、刷新及键盘操作。自行构建 JNI 时，可运行以下命令指定动态库。

```shell
java -Drw.ui=rmlui -Drw.rmlui.library=/absolute/path/librw_rmlui.so -jar game-lib.jar
```

`rw.rmlui.library` 指定动态库的绝对路径。省略时，桌面从插件 JAR 内的 `META-INF/natives/<平台>/` 解包加载，Android 使用 `System.loadLibrary("rw_rmlui")`。桌面 JNI 分发包通过 `:UI-Plugin:RmlUi-libRocket:bundleDesktop` 生成，具体产物和检查命令见[插件 README](../UI-Plugin/RmlUi-libRocket/README.md)。Linux 发行包提供 x64、ARM32 和 ARM64 三种架构。原生构建任务为 `:RmlUi:buildNative`。[Gradle 声明](../RmlUi/build.gradle.kts) · [CMake 配置](../RmlUi/Native/CMakeLists.txt)

桌面原生任务使用 PATH 中的 CMake，支持 `-PrmluiSourceDir=<源码目录>` 和以分号分隔的 `-PnativeCmakeArgs=<CMake参数>`。Windows 使用 Ninja Multi-Config，先打开匹配目标架构的 MSVC 开发环境；构建 x86 时用 `-PnativeJdkHome=<32位JDK17目录>` 指定匹配的 JNI 头文件，并将同一路径传给 `nativeSmokeJavaHome`。libRocket 的新 FreeType 构建使用 x64 环境。

Android 启动页支持导入插件 APK、选择已安装的插件应用、打开配置页和删除导入项。Activity 也接受 `rw.ui` Intent 参数，例如选择 RmlUi：

```shell
adb shell am start -n com.corrodinggames.rts.relaycn.libgdx/kim.der.relaycn.rwgdx.host.RwGdxActivity --es rw.ui rmlui
```

外部插件的模块介绍、构建任务和产物见 [UI-Plugin](../UI-Plugin/README.md)，加载目录与存储方式见[插件说明](architecture.md#替换-ui)。

## Android

Android 构建使用 1.15 原版 APK、从该 APK 提取并转换的游戏类 JAR、Android SDK Platform 35 和 Build Tools 35.0.0。APK 用于资源处理和组包，游戏类 JAR 提供编译接口。独立 RmlUi 插件还需要 NDK r28c、CMake 3.24 或更高版本和 Ninja，以构建四种 ABI 的 JNI 库。

| 参数 | 用途 |
| --- | --- |
| `originalAndroidJar` | 与目标 APK 对应的游戏类 JAR，供 Kotlin 编译 |
| `originalApk` | 原版 APK，供资源编译、补丁和打包。`compileKotlin` 和 `classes` 也需要此参数 |
| `androidSdk` | SDK 根目录，默认读取 `ANDROID_HOME` |
| `androidBuildTools` | `build-tools/` 下的目录名，默认 `35.0.0` |
| `apktoolJar` | 可选，Apktool 2.12.1 JAR 路径；默认下载到 `.cache/tools/apktool-2.12.1.jar` 并核对 SHA-256 |
| `androidNdk` | NDK 根目录；未设置时读取 `ANDROID_NDK_HOME`，再使用 SDK 的 `ndk/28.2.13676358` |
| `cmakeExecutable` | CMake 可执行文件路径，默认 `cmake` |
| `ninjaExecutable` | Ninja 可执行文件路径；省略时由 CMake 查找 |
| `rmluiSourceDir` | 可选，本地 RmlUi 6.3 源码；省略时从固定 Git 修订取得 |
| `freetypeSourceDir` | 可选，本地 FreeType 2.14.3 源码；省略时下载并核验源码归档 |

```shell
gradle :Core:compileKotlin :Android:classes -PframeworkLocal "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

资源任务解码原 APK、合并官方 Android 后端的 AAR 资源、生成 R 类，并核对原版资源 ID。离线构建需提前缓存 Apktool，或传入 `-PapktoolJar=/tools/apktool-2.12.1.jar`。下列命令生成 `Android/build/outputs/rusted-warfare-libgdx-debug.apk`。

```shell
gradle :Android:bundleDebug -PframeworkLocal "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk" "-PandroidNdk=/opt/android-ndk-r28c"
```

`RwGdxActivity` 通过 `DefaultAndroidGameIntegration` 创建渲染器和游戏客户端。游戏包保留引擎和 libGDX 后端，UI 插件独立发行。APK 包名为 `com.corrodinggames.rts.relaycn.libgdx`，可以与原版 1.15 同时安装。

调试密钥写入 `Android/build/signing/`。后续覆盖安装同包名的调试版本时需沿用这把密钥。

## GitHub Actions

根目录的 [libgdx.yml](../.github/workflows/libgdx.yml) 使用固定的远端 Framework，检查 Windows 与 Linux 宿主，并在七种桌面平台构建 RmlUi JNI。成功汇总后，下载列表保留三个入口：

| 文件 | 内容 |
| --- | --- |
| `game-all.jar` | 游戏与五种内嵌 UI，自动选择本机 JNI |
| `desktop-modular.zip` | `game-lib.jar` 与 `plugins/` 下五个可独立替换的 UI JAR |
| `android.zip` | 已签名游戏 APK 与四个可独立安装的 UI APK |

桌面包需要 Java 17+ 及原版素材。RmlUi 与 libRocket 自带所需 FreeType，libRocket 支持 Windows x86/x64 和 Linux x64。桌面汇总结束后，无论成败，`cleanup-staging` 都会清理当次运行的 `_stage-*` 中间包。独立的 Desktop-LwJGL3 工作流将其发行 JAR 归入一个 ZIP。

每次 **libGDX** 工作流都构建 Android 游戏与插件，从 [All-Res-Files 的 Android 1.15 Release](https://github.com/RELAY-CN/All-Res-Files/releases/tag/android-1.15) 下载 `1.15.apk` 和 `1.15.jar` 到根目录 `dependence/`，分别核对固定 SHA-256。两者是同一份 1.15 APK 及其转换 JAR，本地构建也可将这两个路径传给 `originalApk` 和 `originalAndroidJar`。下载文件不纳入 Git。

工作流安装 SDK 35、NDK r28c 和 Ninja，运行 Android 检查；游戏与支持 Android 的插件使用同一正式签名。原版 libRocket 当前只提供桌面插件。

正式签名读取 JSON secret `RELAYCN_GITHUBACTION` 的 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。根目录 `scripts/prepare-signing.py` 将密钥放入 runner 临时目录，密码通过环境变量传给签名工具。`bundleRelease` 生成正式 APK，`bundleDebug` 保留本地调试用途。插件配置页支持 Android 12+ 动态色，选择结果返回宿主。

## 运行检查

Windows x64 已验证外置插件选择页及五套 UI 启动。Linux x86-64 桌面已从 RmlUi 中文菜单进入 *Bridges Over Lava*。Android 9 x86-64 模拟器已从移动菜单进入 *Dividing River*，验证暂停、继续、保存设置和返回选择页后重新启动。Windows x64 与 Android 9 x86-64 模拟器已通过本机 TCP 转发使用原版协议互为房主，验证私有房密码、聊天和开局。公网目录、中转、Android 实体设备和其他 ABI 仍待实测。[运行画面](../README.md#运行画面)
