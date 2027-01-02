# Android

采用官方 libGDX Android backend 的游戏宿主，负责 Activity、触摸、绘图、音频、游戏客户端和外部插件安装。从桌面图标启动时，`PluginPickerActivity` 显示插件选择页。点击「启动游戏」进入 `RwGdxActivity`，由 `DefaultAndroidGameIntegration` 创建引擎适配。

[项目概览](../README.md) · [Android 构建](../docs/build.md#android) · [UI 插件](../UI-Plugin/README.md)

![Android Activity 装配游戏客户端、共用绘图与插件 UI](../docs/images/architecture.svg)

## 构建调试包

需要同一份 1.15 原版 APK 及其转换游戏类 JAR、Android SDK Platform 35 和 Build Tools 35.0.0。按构建指南准备 JDK、Gradle，从仓库根目录执行。

```shell
gradle :Android:bundleDebug "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

输出为 `Android/build/outputs/rusted-warfare-libgdx-debug.apk`，包名为 `com.corrodinggames.rts.relaycn.libgdx`。构建会解码原资源、生成 R 类、应用 Framework 补丁并重打包。Apktool、离线资源和签名参数见构建指南。

正式发行使用相同输入运行 `:Android:bundleRelease`，产物为 `Android/build/outputs/rusted-warfare-libgdx.apk`。签名读取 `RW_SIGNING_KEYSTORE`、`RW_SIGNING_ALIAS`、`RW_SIGNING_STORE_PASSWORD` 和 `RW_SIGNING_KEY_PASSWORD`。

## 插件与源码

启动页支持导入插件 APK 或选择已安装的插件应用，导入文件保存在应用私有 `filesDir/plugins`。默认界面 [RmlUi](../UI-Plugin/RmlUi-libRocket/README.md#android-插件) 与 [libRocket](../UI-Plugin/libRocket/README.md#android-插件) 共用移动版触控菜单。两个 APK 各自携带对应引擎的原生库，任选一个即可启动。

宿主只准备选中插件及其依赖的 DEX 和当前 ABI 原生库。游戏出错退回选择页后，可以在同一进程中再次启动。包含 JNI 的同一组插件复用类加载器，避免 ART 拒绝重复打开共享库。插件或依赖更新后使用独立目录和新加载器。每次进入游戏都会创建新的界面和引擎适配实例。

入口源码位于 `src/main/kotlin/kim/der/relaycn/rwgdx/host/`，包括 `RwGdxActivity`、`AndroidGameApplication`、`AndroidPluginLoader` 和 `PluginPickerActivity`。真实设备与各 ABI 的验收范围见根 README 和构建文档。
