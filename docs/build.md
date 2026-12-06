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

```shell
java -jar game-lib.jar
```

源码入口是 `DesktopLauncher`，窗口由 `Lwjgl3Application` 创建。

## 选择界面

桌面 JNI 库可在仓库根目录通过现有任务构建，需先准备 CMake 3.24 或更新版本与本机 C/C++ 工具链：

```shell
gradle :RmlUi:buildNative
```

构建目录为 `RmlUi/build/native/`，动态库位置随 CMake 生成器与平台变化；将实际产物路径传给下面的 `rw.rmlui.library`。

默认界面为 Classic UI 插件（`classic`），以原版素材绘制 Scene2D 控件。使用 `-Drw.ui=libgdx` 可选择标准 Scene2D 界面。桌面包也包含 RmlUi 工厂。准备与 JVM 架构匹配的 JNI 动态库后，在游戏目录运行以下命令。

```shell
java -Drw.ui=rmlui -Drw.rmlui.library=/absolute/path/librw_rmlui.so -jar game-lib.jar
```

`rw.rmlui.library` 指定动态库的绝对路径，省略时通过 `System.loadLibrary("rw_rmlui")` 查找。Linux x86 和 x86-64 的 JNI 库均已编译。原生构建任务为 `:RmlUi:buildNative`。[Gradle 声明](../RmlUi/build.gradle.kts) · [CMake 配置](../RmlUi/Native/CMakeLists.txt)

桌面原生任务使用 PATH 中的 CMake，支持 `-PrmluiSourceDir=<源码目录>` 和以分号分隔的 `-PnativeCmakeArgs=<CMake参数>`。Linux x86 JNI 库需要 32 位 JVM 和对应后端依赖，当前桌面发行包使用 x86-64 后端。

Android 在创建 Activity 时读取 `rw.ui` Intent 参数。结束已有实例后可用以下命令选择 RmlUi，也可将 `rmlui` 换成 `classic` 或 `libgdx`。

```shell
adb shell am start -n com.corrodinggames.rts.relaycn.libgdx/kim.der.relaycn.rwgdx.host.RwGdxActivity --es rw.ui rmlui
```

外部插件的打包、加载目录与存储方式见[插件说明](architecture.md#替换-ui)。

## Android

Android 构建使用 1.15-ZX 原版 APK、从该 APK 提取并转换的游戏类 JAR、Android SDK Platform 35 和 Build Tools 35.0.0。APK 用于资源处理和组包，游戏类 JAR 提供编译接口。完整打包还需要 NDK r28c、CMake 3.24 或更高版本和 Ninja，以构建四种 ABI 的 RmlUi JNI 库。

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

`RwGdxActivity` 通过 `DefaultAndroidGameIntegration` 创建渲染器和游戏客户端。打包任务合并 DEX、插件和 UI 工厂注册，以及 `armeabi-v7a`、`arm64-v8a`、`x86`、`x86_64` 的 libGDX 与 RmlUi 动态库，随后执行对齐与调试签名。APK 包名为 `com.corrodinggames.rts.relaycn.libgdx`，可以与原版 1.15-ZX 同时安装。

调试密钥写入 `Android/build/signing/`。后续覆盖安装同包名的调试版本时需沿用这把密钥。

## GitHub Actions

根目录的 [libgdx.yml](../.github/workflows/libgdx.yml) 在每次 push 时分别构建 Windows x64 和 Linux x64。
它使用固定的远端 Framework，运行桌面生命周期检查，生成游戏 JAR 与对应平台的 RmlUi JNI 库，分别提供下载。
游戏 JAR 需要 Java 17 或更新版本及原版素材；默认 Classic UI 不依赖额外的 RmlUi JNI 库。
选择 RmlUi 时，将下载的 `rw_rmlui.dll` 或 `librw_rmlui.so` 路径传给 `rw.rmlui.library`。

Android 可在手动运行 **libGDX** 工作流时勾选 `build_android`。先设置仓库 secret `RW_ANDROID_INPUTS_URL`，
指向根目录包含 `original.apk` 和 `original.jar` 的 ZIP；两者必须是同一份 1.15-ZX APK 及其转换 JAR。
缺少输入会明确失败。工作流安装 SDK 35、NDK r28c 和 Ninja，运行 Android 检查并生成含四种 ABI 的 APK。
每次运行生成独立的调试签名；不同运行的 APK 不能直接覆盖安装，需先卸载旧包，卸载会清除其应用数据。

## 运行检查

Linux x86-64 桌面已从 RmlUi 中文菜单进入 *Bridges Over Lava*。Android 9 x86-64 模拟器已从 Classic UI 菜单进入 *1v3 Island*，按返回键暂停后可选择 Continue 回到同一局。跨平台联机和 Android 实体设备仍待实测。[运行画面](../README.md#运行画面)
