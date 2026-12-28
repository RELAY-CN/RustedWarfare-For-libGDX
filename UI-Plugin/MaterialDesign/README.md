# Material Design

为 libGDX 游戏宿主提供 Material 导航与卡片布局，使用深色主题和圆角控件。插件 UI ID 为 `material`，通过 `MaterialUiPlugin` 注册界面工厂。

[插件总览](../README.md) · [项目概览](../../README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![设计界面通过 Core 和 Framework 契约使用宿主业务](../../docs/images/architecture.svg)

## 界面与依赖

插件以 `compileOnly` 方式依赖 Core，宿主提供 Framework 与 libGDX 运行时。工厂优先使用宿主提供的 `GameUiTheme`，缺省使用 `MaterialUiTheme`，主题和入口位于 `src/main/kotlin/kim/der/relaycn/rwgdx/material/`。

单人、联机、房间、设置、存档、回放等页面由 Core 维护。具体操作是否可用取决于宿主公布的 `GameContentCapability`，完整平台运行仍随五模块整合验证。

## Android 动态色

Android 12 及以上默认使用系统壁纸色。安装 Material 插件应用后，在游戏启动页选择“配置已安装插件”，打开 Material，切换“使用系统壁纸动态色”并点击“应用到游戏”。下次启动时，宿主按当前壁纸重新取色。关闭开关后使用插件内置配色。

从桌面图标打开插件可先保存选择，再从游戏启动页打开配置并应用。Android 11 及以下使用内置配色。

## 构建与安装

按构建指南发布本地依赖后，从仓库根目录执行。

```shell
gradle :UI-Plugin:MaterialDesign:bundleDesktop -PframeworkLocal
```

桌面产物为 `UI-Plugin/MaterialDesign/build/libs/MaterialDesign.jar`。通过宿主启动页导入，或放入游戏 JAR 同级 `plugins/`，再以 `-Drw.ui=material` 选择。

Android 需要 SDK Platform 35 与 Build Tools 35.0.0。

```shell
gradle :UI-Plugin:MaterialDesign:alignApk -PframeworkLocal "-PandroidSdk=/opt/android-sdk"
```

待签名 APK 位于 `UI-Plugin/MaterialDesign/build/outputs/MaterialDesign-unsigned.apk`。配置签名后改用 `:UI-Plugin:MaterialDesign:bundleRelease`，生成同目录的 `MaterialDesign.apk`。签名与导入要求见[插件总览](../README.md#打包与安装)。

模块提供 `uiBoundaryCheck`，已挂到 `check`。可在仓库根目录运行 `gradle :UI-Plugin:MaterialDesign:check -PframeworkLocal` 检查界面边界。
