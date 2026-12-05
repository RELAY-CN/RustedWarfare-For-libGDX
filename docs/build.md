# 构建与运行

在本项目根目录运行下列命令。Gradle 模块名区分大小写：`Core`、`Desktop`、`Android`、`RmlUi`、`Desktop-LwJGL3`、`Java-Doc`。LWJGL3 技术探索的命令见[模块构建文档](../Desktop-LwJGL3/docs/build.md)。

## 环境与框架依赖

使用 JDK 25 与 Gradle 9.2.1；Desktop 编译目标为 Java 17，Core/Android 为 Java 8。依赖包括 libGDX 1.13.1 和 Framework 的 `API`、`API-Desktop-Hook`、`API-Desktop-Tools`、`API-Mobile-Hook`。仅有 JDK 17 运行环境不足以替代这里的构建环境。

当前开发版本建议使用 Maven Local：先在 ASM-Framework 仓库执行 `gradle publishToMavenLocal -PreleaseVersion=local -PunsignedLocal`，再在 Framework-Api 仓库执行：

```shell
gradle build publishToMavenLocal -PasmLocal
```

随后本项目命令使用 `-PframeworkLocal`。省略该参数会解析根 `build.gradle` 固定的 JitPack 修订；修改中的公共 API 不一定已包含在该修订中。

## Desktop

准备完整原版 1.15 游戏目录，其中至少应有 `game-lib.jar`、`libs/android.jar`、`libs/android-platform-lib.jar` 及运行素材。先检查源码，再执行组包：

```shell
gradle :Core:compileKotlin :Desktop:compileKotlin -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
gradle :Desktop:bundleGame -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

`bundleGame` 调用 Framework 的 `HostedGameCli`，输出 `Desktop/build/dist/game-lib.jar`。将产物放入游戏目录副本后，从该副本目录启动；地图、字体和音频仍需原版素材：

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

默认界面为 Scene2D（`libgdx`）。RmlUi 工厂已随桌面模块依赖引入；准备与 JVM 架构匹配的 JNI 动态库后，在游戏目录运行：

```shell
java -Drw.ui=rmlui -Drw.rmlui.library=/absolute/path/librw_rmlui.so -jar game-lib.jar
```

`rw.rmlui.library` 接受动态库绝对路径，省略时通过 `System.loadLibrary("rw_rmlui")` 查找。Linux x86 和 x86-64 均可编译，x86-64 已从菜单进入单人地图。原生构建参数见 [RmlUi 构建脚本](../RmlUi/build.gradle)与 [CMake 配置](../RmlUi/Native/CMakeLists.txt)。

## Android

Android 使用 1.15-ZX 原版输入、Android SDK Platform 35 和 Build Tools 35.0.0。源码编译需要从对应 APK 提取并转换的游戏类 JAR；APK 本身不能替代 compileOnly JAR。

| 参数 | 用途 |
| --- | --- |
| `originalAndroidJar` | 与目标 APK 对应的游戏类 JAR，供 Kotlin 编译 |
| `originalApk` | 原版 APK，供资源编译、补丁和打包；`compileKotlin`、`classes` 也需要 |
| `androidSdk` | SDK 根目录；也可使用 `ANDROID_HOME` |
| `androidBuildTools` | `build-tools/` 下的目录名，默认 `35.0.0` |
| `apktoolJar` | 可选，Apktool 2.12.1 JAR 路径；默认下载到 `.cache/tools/apktool-2.12.1.jar` 并核对 SHA-256 |

```shell
gradle :Core:compileKotlin :Android:classes -PframeworkLocal "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

若本机 Build Tools 目录名为 `android-15`、内容实际为版本 35，追加 `-PandroidBuildTools=android-15`。不要把这个目录名当成 SDK API 15。

资源任务解码原 APK、合并官方 Android backend 的 AAR 资源、生成 R 类，并逐项核对原版资源 ID。离线构建需提前缓存 Apktool，或传入 `-PapktoolJar=/tools/apktool-2.12.1.jar`。完整打包命令输出到 `Android/build/outputs/rusted-warfare-libgdx-debug.apk`：

```shell
gradle :Android:bundleDebug -PframeworkLocal "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

`RwGdxActivity` 通过 `DefaultAndroidGameIntegration` 创建渲染器和游戏客户端。打包任务合并 DEX、UI 工厂注册和四种 ABI 的 libGDX 动态库，随后执行对齐与调试签名。APK 包名为 `com.corrodinggames.rts.relaycn.libgdx`，可以与原版 1.15-ZX 同时安装。

调试密钥写入 `Android/build/signing/`。后续覆盖安装同包名的调试版本时需沿用这把密钥。

## 运行检查

Linux x86-64 的 RmlUi 菜单已运行 *Bridges Over Lava*。Android 9 x86-64 模拟器使用 Scene2D 进入 *1v3 Island*，按返回键暂停，点 Continue 回到同一局。两端游戏画面见[项目首页](../README.md)。跨平台联机和 Android 实体设备仍需实测。
