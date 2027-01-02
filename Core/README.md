# Core

桌面与 Android 宿主共用的 libGDX 适配层，提供画布、图片、字体、Scene2D 页面、输入模型和插件装配。它依赖 Framework API、libGDX 与 FreeType。

[项目概览](../README.md) · [宿主架构](../docs/architecture.md) · [UI 插件](../UI-Plugin/README.md)

![Core 为平台宿主、绘图和可替换 UI 提供共用能力](../docs/images/architecture.svg)

## 源码入口

源码位于 `src/main/kotlin/kim/der/relaycn/rwgdx/`。

| 入口 | 职责 |
| --- | --- |
| `graphics/GdxCanvas` | 画布、离屏目标与批次绘制 |
| `graphics/GdxImage`、`GdxPaint` | 图片与画笔适配 |
| `ui/DefaultGameUi` | 消费 Framework 命令和内容模型的 Scene2D 页面 |
| `plugin/GdxPlugins` | 发现声明、装载所选插件、装饰客户端和关闭资源 |
| `host/ProtocolGameHost` | 管理协议房间、可见单位与迷雾变化，向两个平台分派引擎操作 |

UI 插件选择主题及布局，实际业务和内容能力由宿主提供。平台窗口、Android Activity 和原版引擎装配位于各平台模块。

## 构建

按[构建指南](../docs/build.md#环境与框架依赖)准备环境后，在仓库根目录执行。

```shell
gradle :Core:compileKotlin :Core:jar
```

库产物位于 `Core/build/libs/`，目标字节码为 Java 8。平台运行验证需使用 Desktop 或 Android 宿主。
