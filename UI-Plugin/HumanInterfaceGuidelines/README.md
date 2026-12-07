# Human Interface Guidelines

为 libGDX 游戏宿主提供明亮主题、分组内容和自适应分栏，宽屏使用侧栏。插件 UI ID 为 `hig`，通过 `HigUiPlugin` 注册界面工厂。

[插件总览](../README.md) · [项目概览](../../README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![设计界面通过 Core 和 Framework 契约使用宿主业务](../../docs/images/architecture.svg)

## 界面与依赖

插件以 `compileOnly` 方式依赖 Core，宿主提供 Framework 与 libGDX 运行时。工厂创建 `DefaultGameUi(HigUiTheme, GameUiLayout.HIG)`，主题和入口位于 `src/main/kotlin/kim/der/relaycn/rwgdx/hig/`。

单人、联机、房间、设置、存档、回放等页面由 Core 维护。具体操作是否可用取决于宿主公布的 `GameContentCapability`，完整平台运行仍随五模块整合验证。

## 构建与安装

按构建指南发布本地依赖后，从仓库根目录执行。

```shell
gradle :UI-Plugin:HumanInterfaceGuidelines:bundleDesktop -PframeworkLocal
```

桌面产物为 `UI-Plugin/HumanInterfaceGuidelines/build/libs/HumanInterfaceGuidelines.jar`。通过宿主启动页导入，或放入游戏 JAR 同级 `plugins/`，再以 `-Drw.ui=hig` 选择。

Android 需要 SDK Platform 35 与 Build Tools 35.0.0。

```shell
gradle :UI-Plugin:HumanInterfaceGuidelines:alignApk -PframeworkLocal "-PandroidSdk=/opt/android-sdk"
```

待签名 APK 位于 `UI-Plugin/HumanInterfaceGuidelines/build/outputs/HumanInterfaceGuidelines-unsigned.apk`。配置签名后改用 `:UI-Plugin:HumanInterfaceGuidelines:bundleRelease`，生成同目录的 `HumanInterfaceGuidelines.apk`。签名与导入要求见[插件总览](../README.md#打包与安装)。
