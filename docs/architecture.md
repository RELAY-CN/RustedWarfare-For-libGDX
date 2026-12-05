# 宿主、绘图与可替换 UI

![宿主与 UI 分层原理图](images/architecture.svg)

源码职责原理图；运行界面见[项目首页](../README.md)，构建命令见[构建与运行](build.md)。

## 模块职责

| 模块 | 内容 |
| --- | --- |
| `Core` | `GdxCanvas`、`GdxImage`、`GdxPaint` 与默认 Scene2D UI |
| `Desktop` | `DesktopLauncher`、桌面引擎适配、输入、音频与组包入口 |
| `Android` | `RwGdxActivity`、`AndroidGameRenderer`、`AndroidGameClient`、触摸与生命周期适配 |
| `RmlUi` | `RmlGameUiFactory`、RML 页面、libGDX 绘制回调与 JNI 桥 |
| `Desktop-LwJGL3` | 保留旧桌面兼容路径的技术探索 |
| `Java-Doc` | 聚合上述模块的 Dokka 文档 |

Framework 的 `API` 定义 `GameClient`、`GameUi`、`UiHost` 和 `GameUiController`。平台 client 负责将命令、快照、事件映射到原版引擎；UI 通过这些接口工作，不直接持有平台 Activity 或混淆引擎类型。

## 一帧如何执行

桌面入口调用 `Lwjgl3Application(DesktopGameApplication(), config)`。Android 入口继承 `AndroidApplication`，通过 `initialize` 安装 `AndroidGameApplication`。两个宿主均由 libGDX 驱动帧循环，使用引擎标志抑制原版自行启动第二条游戏线程。

宿主先开始绘图帧、推进引擎，再结束游戏绘图并绘制 UI。桌面通过 `DesktopGameRenderer` 将原版绘图接口接到 Core；Android 通过 `AndroidGameRenderer` 和 `AndroidFrameCanvas` 对接原版绘图接口。`RwGdxActivity` 直接创建 `DefaultAndroidGameIntegration`，由它提供 Android 渲染器和客户端。

输入优先交给 UI，未消费的游戏输入再送到引擎。窗口或 Surface 尺寸变化同步到渲染器、引擎与 UI；关闭时分别释放 UI、client 和绘图资源。

## 替换 UI

默认工厂是 `DefaultGameUiFactory`，ID 为 `libgdx`。Scene2D 和 RmlUi 均提供单人、建房、加入、房间、地图、设置与暂停页。桌面和 Android 的 `GameClient` 将 UI 命令接到各自的原版引擎，覆盖房间配置、队伍、踢人、开局、聊天及设置保存；当前 Android 客户端拒绝切换为观战者。入房使用异步连接，并处理取消、握手超时与过期回调。

自定义界面实现 Framework 的 `GameUiFactory`，并在 classpath 上提供 ServiceLoader 描述文件：

```text
META-INF/services/kim.der.relaycn.rwframework.ui.GameUiFactory
```

文件内容是一行工厂的全限定类名。桌面启动参数示例：

```shell
java -Drw.ui=my-ui -jar game-lib.jar
```

`my-ui` 必须与工厂的 `id` 一致，找不到时明确报错。Android 也读取 `rw.ui` 系统属性，但设置方式由应用启动集成负责，不提供桌面式 `java -jar` 入口。实际替换与生命周期通过 `GameUiController` 管理。

## RmlUi

[RmlUi](https://github.com/mikke89/RmlUi) 通过 `RmlGameUiFactory`（ID 为 `rmlui`）接入同一 `GameUi` 接口。`RmlNative` 用 JNI 传递几何、纹理、裁剪、输入与按钮事件；`RmlRenderer` 使用 libGDX 绘图。原生端不持有游戏引擎对象，调用限定在渲染线程。

Linux x86 与 x86-64 原生库已编译，Linux x86-64 已从 RmlUi 中文菜单进入单人地图 *Bridges Over Lava*，对应画面见[项目首页](../README.md)。Linux x86 完整客户端、Android 和 Windows 的 RmlUi 运行、跨平台联机仍需验证。选择 RmlUi 和指定动态库的方法见[构建文档](build.md#选择界面)。

## LWJGL3 模块

`Desktop-LwJGL3` 是普通 Gradle 子模块，保留 Slick/libRocket 兼容链，用于 LWJGL3 窗口、输入、离屏绘制和音频的技术探索。它与 `Desktop`、`Android` 共用根构建和 Dokka 聚合；`Desktop` 不依赖该模块运行。

## 图片来源

`images/architecture.svg` 为源码职责原理图。`images/gdx-rmlui-menu.png` 为 Linux 桌面 RmlUi 菜单与地图绘制截图。LWJGL3 模块的 Windows 游戏画面和中文输入法示例见[模块首页](../Desktop-LwJGL3/README.md)。
