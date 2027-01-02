# Rusted Warfare · libGDX

用 libGDX 在桌面和 Android 上运行《铁锈战争》1.15。两端复用原版游戏逻辑与地图，默认界面 `rmlui` 在桌面读取原版 RML，在 Android 加载独立的触控菜单。

[下载构建产物](https://github.com/RELAY-CN/RustedWarfare-For-libGDX/actions/workflows/libgdx.yml) · [从源码构建](docs/build.md) · [选择 UI 插件](UI-Plugin/README.md) · [架构说明](docs/architecture.md)

| 运行方式 | 下载文件 | 启动步骤 |
| --- | --- | --- |
| 桌面整包 | `game-all.jar` | 放入原版 1.15 游戏目录的副本，用 Java 17+ 运行 `java -jar game-all.jar`。内含五个界面插件。 |
| 桌面独立插件 | `desktop-modular.zip` | 解压到游戏目录副本，保持 `plugins/` 与 `game-lib.jar` 同级，运行 `java -jar game-lib.jar`。 |
| Android | `android.zip` | 安装游戏 APK，在启动页导入界面 APK，或选择已安装的插件应用。 |

macOS 启动时在 `-jar` 前加 `-XstartOnFirstThread`。Android 提供 RmlUi、libRocket、Material、HIG 和 Fluent 五个独立界面 APK。桌面上的 libRocket 依赖原版 `rocketConnector`，支持 Windows x86/x64 和 Linux x64。

## 运行画面

| Linux x86-64 · RmlUi 中文主菜单 | Linux x86-64 · Bridges Over Lava |
| --- | --- |
| ![桌面 RmlUi 中文主菜单](docs/images/gdx-rmlui-menu.png) | ![桌面单人对局中的工程车、建造栏和小地图](docs/images/linux-bridges-over-lava.png) |

| Android · 遭遇战选图 | Android · Interlocked 对局 |
| --- | --- |
| ![非常困难难度，5 个 AI，其中 2 个盟友](docs/images/android-rmlui-maps.png) | ![选中工程车后右侧显示建造栏，右上显示资金与收入](docs/images/android-interlocked.png) |

上方两张 Android 截图来自 `33bc670` 在 Android 9 x86-64 模拟器上的运行。进入[触控主菜单](docs/images/android-rmlui-menu.png)后，选择单人战役或遭遇战。选中工程车，点建造栏里的建筑，再点地图预览位置，最后点左下角的勾确认。[战役第一关 Dividing River](docs/images/android-dividing-river.png)

Windows x64 和 Android 9 模拟器已通过本机 TCP 转发互为房主，使用原版协议验证私有房密码、聊天和开局。公网目录、中转和 Android 实体设备仍待验证。

### 在游戏内切换界面

进入设置，找到「UI 框架（下次启动生效）」，选择已启用的界面并保存。返回启动页后再次启动游戏即可切换。桌面端重启游戏后生效，`-Drw.ui` 可临时指定本次启动的界面。

| RmlUi · 在设置中选择 `ai-agent` | 重启后 · Material 插件提供的主菜单 |
| --- | --- |
| ![Android 设置页底部显示下次启动的界面为 ai-agent](docs/images/android-ui-selection.png) | ![Material 主菜单显示游戏、联机、资料库和设置](docs/images/android-material-menu.png) |

这组画面来自 Android 9 x86-64 模拟器，分辨率为 640 × 480。`ai-agent` 和 `material` 由同一个插件提供，使用相同的菜单布局。

## 宿主与插件

![桌面和 Android 宿主通过 Framework 连接界面、客户端和原版引擎，UI 绘制后按需读回窗口](docs/images/architecture.svg)

界面通过 `GameClient` 提交操作，通过 `GameUiController` 接收状态。宿主默认使用原版协议 `legacy`。插件加载、协议选择与截图时机见[宿主架构](docs/architecture.md)。

## 文档

| 模块 | 介绍 |
| --- | --- |
| [Core](Core/README.md) | 共用绘图、Scene2D 页面与插件接入 |
| [Desktop](Desktop/README.md) | 桌面宿主、游戏组包和插件选择 |
| [Android](Android/README.md) | Android 宿主、资源组包和 APK 插件 |
| [Plugin-Android](Plugin-Android/README.md) | 已安装插件的配置页、设置回传与 Material 动态色 |
| [RmlUi](RmlUi/README.md) | JNI 与 libGDX 渲染桥 |
| [UI-Plugin](UI-Plugin/README.md) | 五个独立界面的介绍、构建和安装 |
| [Java-Doc](docs/java-doc.md) | 聚合模块 API 文档；配置位于 `Java-Doc/build.gradle.kts`，注释由各源码模块维护 |
| [Desktop-LwJGL3](Desktop-LwJGL3/README.md) | Slick / libRocket 兼容路径的技术探索 |

- [构建与运行](docs/build.md)
- [架构与 UI 替换](docs/architecture.md)
- [生成 Java-Doc](docs/java-doc.md)

## LWJGL3 技术探索

早期的 LWJGL3 桌面移植保留为普通 Gradle 子模块 `Desktop-LwJGL3`。源码和提交历史已迁入本仓库，原独立远程仓库已删除。[模块说明](Desktop-LwJGL3/README.md)
