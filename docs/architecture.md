# 宿主、绘图与可替换 UI

![宿主与 UI 分层原理图](images/architecture.svg)

## 模块职责

| 模块 | 内容 |
| --- | --- |
| `Core` | `GdxCanvas`、`GdxImage`、`GdxPaint` 与共享 Scene2D 控件 |
| `Desktop` | `DesktopLauncher`、桌面引擎适配、输入、音频与组包入口 |
| `Android` | `RwGdxActivity`、`AndroidGameRenderer`、`AndroidGameClient`、触摸与生命周期适配 |
| `RmlUi` | 原版 RML 路径加载、libGDX 绘制回调与 JNI 桥 |
| `UI-Plugin/libRocket` | 桌面原版连接器与 Android libRocket 插件，注册 `librocket` |
| `UI-Plugin/RmlUi-libRocket` | 默认 `rmlui`，桌面原版文档和 Android 独立触控菜单 |
| `UI-Plugin/MaterialDesign` | Material 导航与卡片界面，注册 `material` |
| `UI-Plugin/HumanInterfaceGuidelines` | 分组界面与自适应分栏，注册 `hig` |
| `UI-Plugin/FluentDesign` | Fluent 侧栏与命令区，注册 `fluent` |
| `Desktop-LwJGL3` | 保留旧桌面兼容路径的技术探索 |
| `Java-Doc` | 使用 Dokka 聚合宿主、桥接库与五个插件的 API 文档 |

Framework 的 `API` 定义 `GameClient`、`GameUi`、`UiHost` 和 `GameUiController`。宿主通过 `GdxPlugins` 将平台客户端或选定协议包装为 `PluginGameClient`，再交给 Controller 和 UI；装饰层转发命令与事件，并合并插件设置快照。Controller 读取初始快照，通过 `UiHost.post` 投递后续订阅；平台客户端负责与原版引擎交互。

## 一帧如何执行

桌面入口调用 `Lwjgl3Application(DesktopGameApplication(), config)`。Android 入口继承 `AndroidApplication`，通过 `initialize` 安装 `AndroidGameApplication`。两个宿主均由 libGDX 驱动帧循环，使用引擎标志抑制原版自行启动第二条游戏线程。

宿主在绘图帧内推进引擎，再绘制 UI。桌面通过 `DesktopGameRenderer` 将原版绘图接口接到 `Core`。Android 入口 `RwGdxActivity` 直接创建 `DefaultAndroidGameIntegration`，由它提供渲染器和客户端。渲染侧通过 `AndroidGameRenderer` 和 `AndroidFrameCanvas` 对接原版绘图接口。

输入优先交给 UI，未消费的游戏输入再送到引擎。窗口或 Surface 尺寸变化会同步到渲染器、引擎与 UI。宿主在原版帧前后调用协议插件的帧回调。关闭时释放 UI、客户端、插件和绘图资源。

插件可通过 `services.find(FrameCapture::class.java)` 请求下一帧。两个宿主在 UI 绘制完成后按需读取窗口，桌面还包含宿主文本框。每个宿主同时接受一个请求，暂停或释放会取消待处理请求。插件应在工作线程等待结果，按 `width` 和 `height` 读取顶行优先的 RGBA8888 字节，按 `logicalWidth` 和 `logicalHeight` 换算输入坐标。

## 替换 UI

默认选择为 `rmlui`，五种界面分别构建和安装。桌面启动时可导入插件 JAR，Android 启动页可导入插件 APK 或选择已安装的插件应用。两端的 `GameClient` 接入房间、开局、聊天与设置，`GameContent` 定义场景、服务器、存档、回放、模组、按键和插件页操作。宿主只声明真实可用的内容能力；未接通的功能会显示不可用原因。

Android 上的 RmlUi 与 libRocket 共用 `AndroidRmlGameUi`、`AndroidMenu` 和同一份移动文档。`RocketStyle` 在视口变化时将相对尺寸与九宫格转换为 libRocket 1.3 可解析的样式。两套原版界面仍在补齐页面脚本与动态内容。三套设计插件共用类型化页面动作，同时保留各自导航和布局。

新插件继承 Framework 的 `BaseGamePlugin` 并提供公开无参构造，在加载时注册 `GameUiFactory`、设置或协议工厂。宿主只按文本读取以下入口索引，不提前构造未选插件。

```text
META-INF/services/kim.der.relaycn.rwframework.plugin.GamePlugin
```

索引填写入口类的全限定名，同时提供唯一的 `META-INF/rw-plugins/<全限定入口类名>.properties`：

```properties
id=example.ui
version=1.0
apiVersion=1
entryPoint=example.ui.ExampleUiPlugin
uiIds=my-ui
```

可选 `requires` 和 `protocolIds` 使用逗号分隔。声明须与实际 descriptor 和贡献一致；只校验并构造被选 UI、协议及其依赖。旧 `GameUiFactory` 索引需要迁移到插件入口。桌面默认从实际游戏 JAR 同级的 `plugins/` 加载外部 JAR，可用 `-Drw.plugins=<目录>` 覆盖。通过 `rw.ui` 选择工厂。

```shell
java -Drw.ui=my-ui -jar game-lib.jar
```

`my-ui` 必须与工厂的 `id` 一致，找不到时回到插件选择入口。Android 导入到应用私有 `filesDir/plugins`，APK 根目录必须包含有效 DEX、Manifest 和唯一插件声明；也可选择声明 `CONFIGURE_PLUGIN` 的已安装应用。仅准备选中插件及其依赖的 DEX 和当前进程 ABI 原生库。两端的界面切换与生命周期由 `GameUiController` 管理。

Android 的 ART 将已加载的 JNI 库与类加载器绑定。`AndroidPluginNativeLibraries` 按选中归档的路径、顺序和内容摘要隔离提取目录，再按归档序号和 ABI 分目录。进程存活期间，相同原生库路径复用原加载器，纯 DEX 插件组合按次创建。Activity、插件实例和渲染上下文仍按次释放。

插件设置使用 `rw-framework-plugins` 存储，桌面使用 libGDX Preferences，Android 使用应用私有 SharedPreferences。插件与设置事务、注册项和协议实例均由 Framework 管理生命周期。

## 协议扩展

宿主通过 `rw.protocol` 显式选择协议工厂，省略时使用 `legacy` 原版协议。指定不存在的工厂会报错。发现阶段只读取声明，选定协议后才执行插件代码。协议插件提供 `GameClient` 和帧回调，可扩展房间操作、设置与网络行为。

桌面端把 [BetterProtocol](https://github.com/RELAY-CN/RustedWarfare-BetterProtocol-Plugin) 的插件 JAR 放到 `plugins/`，使用 `java -Drw.protocol=betterprotocol -jar game-lib.jar` 启动。Android 在启动页导入 `BetterProtocol.apk`，选择界面和 `betterprotocol` 协议。两端都需要匹配的协议版本。在创建房间或加入前，可通过设置页的「兼容老版原版游戏」选择原版联机。切换模式前先退出当前房间。

两个平台通过 `PluginServices` 注册 Framework 的 `GameProtocolHost`。`Core` 中的 `ProtocolGameHost` 管理内置遭遇战地图、房间和可见帧。`DesktopProtocolHost` 和 `AndroidProtocolHost` 分别对接 1.15 的单位、命令队列与迷雾图层。房主运行模拟并按玩家视野发送完整状态。访客只保留最新可见单位，向房主提交操作，由房主核对单位归属、目标和操作条件后入队。

权威模式支持私有直连。Windows x64 与 Android 9 x86-64 模拟器通过本机 TCP 转发互为房主，实测密码房、中文聊天、访客移动工程车、返回房间再次开局和退房。公开房间和观战仍待支持。

## RmlUi

RmlUi 由 `OriginalRmlUiPlugin`（ID 为 `rmlui`）接入 `GameUi`。`RmlNative` 用 JNI 传递几何、纹理、裁剪、输入、内联事件和 DOM 访问，由 `RmlRenderer` 使用 libGDX 绘图。脚本事件在 JNI 返回后执行，避免重入原生上下文。[RmlUi 项目](https://github.com/mikke89/RmlUi)

桌面由 `OriginalGameScripts` 解释宿主的 `gui/` 文档。Android 加载插件中的 `rw-mobile/menu.rml` 与 `menu.rcss`，通过 `UiAssets` 和游戏资源读取原版图片。`AndroidMenu` 根据触摸方向区分滑条、滚动与点击，使用 `GameNavigation` 维护历史。页面关闭后忽略迟到的命令和输入回调，Surface 重建时保留当前页面和设置草稿。

Windows x64 已验证五种界面启动。Linux x86-64 与 Android 9 x86-64 已从 RmlUi 菜单进入单人对局。Android 插件包含四种 ABI 的 JNI 库，其余三种 Android ABI 仍待实测。[选择界面](build.md#选择界面) · [运行画面](../README.md#运行画面)

## LWJGL3 模块

`Desktop-LwJGL3` 保留 Slick 和 libRocket 兼容层，用于探索 LWJGL3 窗口、输入、离屏绘制和音频。它作为普通 Gradle 子模块参与根构建和 Dokka 聚合，可以单独打包运行。[模块说明](../Desktop-LwJGL3/README.md)
