# Fluent Design

为 libGDX 游戏宿主提供深色主题、侧栏导航与命令区，随可用宽度调整导航布局。插件 UI ID 为 `fluent`，通过 `FluentUiPlugin` 注册界面工厂。

[插件总览](../README.md) · [项目概览](../../README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![设计界面通过 Core 和 Framework 契约使用宿主业务](../../docs/images/architecture.svg)

## 界面与依赖

插件以 `compileOnly` 方式依赖 Core，宿主提供 Framework 与 libGDX 运行时。工厂创建 `DefaultGameUi(FluentUiTheme, GameUiLayout.FLUENT)`，主题和入口位于 `src/main/kotlin/kim/der/relaycn/rwgdx/fluent/`。

单人、联机、房间、设置、存档、回放等页面由 Core 维护。具体操作是否可用取决于宿主公布的 `GameContentCapability`，完整平台运行仍随五模块整合验证。

## 构建与安装

按构建指南发布本地依赖后，从仓库根目录执行。

```shell
gradle :UI-Plugin:FluentDesign:bundleDesktop -PframeworkLocal
```

桌面产物为 `UI-Plugin/FluentDesign/build/libs/FluentDesign.jar`。通过宿主启动页导入，或放入游戏 JAR 同级 `plugins/`，再以 `-Drw.ui=fluent` 选择。

Android 需要 SDK Platform 35 与 Build Tools 35.0.0。

```shell
gradle :UI-Plugin:FluentDesign:alignApk -PframeworkLocal "-PandroidSdk=/opt/android-sdk"
```

待签名 APK 位于 `UI-Plugin/FluentDesign/build/outputs/FluentDesign-unsigned.apk`。配置签名后改用 `:UI-Plugin:FluentDesign:bundleRelease`，生成同目录的 `FluentDesign.apk`。签名与导入要求见[插件总览](../README.md#打包与安装)。
