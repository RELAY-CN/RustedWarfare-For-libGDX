# UI-Plugin

五个可独立打包、安装和选择的游戏界面模块。宿主提供 Framework 与 Core，插件注册 `GameUiFactory`，通过业务命令、快照和 `GameContent` 使用宿主能力。

[项目概览](../README.md) · [插件发现与生命周期](../docs/architecture.md#替换-ui) · [构建环境](../docs/build.md#环境与框架依赖)

![独立 UI 插件通过公共契约连接桌面和 Android 游戏宿主](../docs/images/architecture.svg)

## 选择界面

| 模块 | UI ID | 展示方式与平台 |
| --- | --- | --- |
| [libRocket](libRocket/README.md) | `librocket` | 桌面加载原版 JNI 与文档，Android 使用 libRocket Core 和移动触控布局 |
| [RmlUi-libRocket](RmlUi-libRocket/README.md) | `rmlui` | 桌面加载原版 RML，Android 使用参考 1.15 APK 的独立触控布局 |
| [MaterialDesign](MaterialDesign/README.md) | `material`、`ai-agent` | Scene2D Material 主题与卡片布局 |
| [HumanInterfaceGuidelines](HumanInterfaceGuidelines/README.md) | `hig` | Scene2D 明亮分组与自适应分栏 |
| [FluentDesign](FluentDesign/README.md) | `fluent` | Scene2D 深色侧栏与命令区 |

三套设计界面支持桌面和 Android，共用 Core 的类型化页面动作，具体功能由宿主公布的内容能力决定。五模块正在整合，原版脚本、全部内容操作和跨平台运行仍需逐项验收。

## 打包与安装

所有命令从仓库根目录执行。各模块的 `bundleDesktop` 生成桌面插件，RmlUi 模块会额外构建和嵌入 JNI 库。具体文件名及原生前提见对应模块 README。

桌面可通过启动页导入 JAR，也可放入游戏 JAR 同级 `plugins/`。首次启动默认使用 `rmlui`。在[游戏设置](../README.md#在游戏内切换界面)中保存选择，下次启动时生效。桌面参数 `-Drw.ui=<UI ID>` 优先于已保存的选择。

五个界面模块均提供 `alignApk` 和 `bundleRelease`。前者生成待签名 APK，后者读取正式签名环境变量并生成发行包。通过宿主启动页导入插件，或选择已安装的插件应用。SDK、签名与 NDK 参数见[Android 构建](../docs/build.md#android)。

顶层 [Plugin-Android](../Plugin-Android/README.md) 基础模块提供共用配置 Activity 与 Android 资源，打包规则由 `buildSrc` 的 `UiPluginPackaging` 维护。`UI-Plugin/` 仅放五个独立插件；共用实现归入 Core、RmlUi 或对应平台基础模块，基础模块不依赖具体主题。插件入口索引和 `.properties` 声明必须与实际注册的 UI ID 一致。
