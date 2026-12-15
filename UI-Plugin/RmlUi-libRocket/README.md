# 原版文档 RmlUi 插件

[插件总览](../README.md) · [RmlUi 渲染桥](../../RmlUi/README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![RmlUi 插件通过 JNI 渲染原版文档并调用宿主业务](../../docs/images/architecture.svg)

入口 `kim.der.relaycn.rwgdx.originalrml.OriginalRmlUiPlugin`，UI ID 为 `rmlui`。插件 JAR 自带 `:RmlUi` 渲染库，宿主只提供 `Core` 与 Framework API。原生源码仍在 `RmlUi/Native`。

桌面加载宿主的 `gui/mainMenu.rml`、相对 RCSS、`translations/` 与字体。支持翻译插值、主菜单平台表达式、原生内联事件、按 ID 的 attribute/inner RML DOM 访问、`click_on_escape` 与文档历史。Android 由 [AndroidMenu](src/main/kotlin/kim/der/relaycn/rwgdx/originalrml/AndroidMenu.kt) 管理触控页面。两端都在 JNI 返回后执行事件，避免重入销毁。

桌面主菜单、单人地图列表与设置页使用 Framework `OriginalGameScripts`，通过强类型命令启动地图及保存宿主公布的设置。已支持 `drawable:`、`assets:`、`base:` 和资源根内相对路径，拒绝越界。完整多人、模组、存档管理、复杂表单与旧版 decorator 尚未全部移植。未知脚本明确抛错。`openAfterHelpPopup` 当前仅打开目标文档。

## 桌面构建与检查

按构建指南准备本地 Framework、CMake 和 C/C++ 工具链，从仓库根目录执行。

```bash
gradle :UI-Plugin:RmlUi-libRocket:bundleDesktop -PframeworkLocal
gradle :UI-Plugin:RmlUi-libRocket:verifyDesktopNative -PframeworkLocal
gradle :UI-Plugin:RmlUi-libRocket:verifyOriginalScripts :UI-Plugin:RmlUi-libRocket:verifyOriginalNative -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

桌面发行包位于 `UI-Plugin/RmlUi-libRocket/build/desktop/`，按构建平台命名，例如 `RmlUi-libRocket_win-x64.jar`。支持 Windows x86/x64、Linux x64/ARM32/ARM64、macOS x64/ARM64，JNI 静态链接 FreeType。Actions 的整包和独立目录 ZIP 合并全部七种 JNI。普通 `build/libs/RmlUi-libRocket.jar` 只包含插件与 RmlUi JVM 类，需另外配置原生库加载。

将对应平台发行包导入桌面宿主，或放入游戏 JAR 同级 `plugins/`，使用 `-Drw.ui=rmlui` 选择。`verifyDesktopNative` 只检查本机 JNI。`verifyOriginalNative` 还会使用原版目录的字体和图片，对桌面与移动文档实际渲染、点击和拖动。

## Android 插件

插件 APK 自带 [移动版 RML 与 RCSS](src/main/resources/rw-mobile/)，标题、按钮、帮助图、地图缩略图、翻译和字体由游戏宿主提供。构建只需准备 SDK Platform 35、Build Tools 35.0.0、NDK r28c、CMake 和 Ninja，无需桌面游戏目录。打包任务生成四种 ABI 的 JNI 库。

主菜单和单人模式参考原版 Android 1.15 布局。点击地图启动对局，在列表上竖向拖动可滚动，横拖滑条可调节音量。设置页的保存键和系统返回键都会提交修改，失败时保留草稿。对局中按返回键可暂停。遭遇战可切换难度，宿主目前固定最多 4 个 AI 对抗玩家。沙盒、外部地图、模组和服务器目录尚未接通，界面会提示原因。[运行截图](../../README.md#运行画面)

```shell
gradle :UI-Plugin:RmlUi-libRocket:alignApk -PframeworkLocal "-PandroidSdk=/opt/android-sdk" "-PandroidNdk=/opt/android-ndk-r28c"
```

待签名产物为 `UI-Plugin/RmlUi-libRocket/build/outputs/RmlUi-libRocket-unsigned.apk`。配置正式签名后运行 `:UI-Plugin:RmlUi-libRocket:bundleRelease`，生成同目录的 `RmlUi-libRocket.apk`。签名变量与宿主导入流程见[插件总览](../README.md#打包与安装)。
