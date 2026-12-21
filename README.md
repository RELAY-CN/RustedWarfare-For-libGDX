# Rusted Warfare · libGDX

用 libGDX 运行《铁锈战争》1.15 的桌面和 Android 客户端，复用原版游戏逻辑、地图与素材。`UI-Plugin/` 提供五个独立界面模块：libRocket、RmlUi-libRocket、MaterialDesign、HumanInterfaceGuidelines 和 FluentDesign，默认选择 `rmlui`。游戏启动页负责安装和选择外部插件，界面通过 Framework 的 `GameUi`、`GameClient` 和 `GameContent` 接入业务。

默认的 RmlUi 插件在桌面加载原版 RML，在 Android 使用参考原版 1.15 APK 的独立触控界面。Windows x64 已启动五个界面。Material、HIG 和 Fluent 已在桌面窗口、窄屏和紧凑横屏下核对导航与联机表单。

Windows x64 与 Android 9 x86-64 模拟器已通过本机 TCP 转发互为房主，使用原版协议验证私有房密码、聊天和开局。候场时房主关房，访客会收到断线提示并可重新加入。已经开局时保留战场，可从暂停菜单离开。公网目录、中转和实体机仍待验证。

## 运行画面

Linux x86-64 桌面已从 RmlUi 中文菜单进入单人地图 *Bridges Over Lava*。[菜单截图](docs/images/gdx-rmlui-menu.png)

![Linux 桌面的 Bridges Over Lava 单人对局，可见工程车、建造栏和小地图](docs/images/linux-bridges-over-lava.png)

Android 9 x86-64 模拟器使用 `rmlui` 插件进入战役第一关 *Dividing River*。已验证选图滚动、设置保存、返回键暂停和继续对局，以及退回插件选择页后在同一进程内重新启动。安装包名为 `com.corrodinggames.rts.relaycn.libgdx`。

两端均可从单人游戏进入沙盒编辑器。Android 建造时先选中工程车，点建造栏里的建筑，再点地图预览位置，最后点左下角的勾确认。已在跨端对局中用这套操作建成陆军工厂。

| Android 主菜单 | 遭遇战选图 |
| --- | --- |
| ![Android 竖排触控主菜单](docs/images/android-rmlui-menu.png) | ![三列缩略图和难度选择](docs/images/android-rmlui-maps.png) |

![Android 9 上的 Dividing River 战役和工程车建造栏](docs/images/android-dividing-river.png)

## 文档

| 模块 | 介绍 |
| --- | --- |
| [Core](Core/README.md) | 共用绘图、Scene2D 页面与插件接入 |
| [Desktop](Desktop/README.md) | 桌面宿主、游戏组包和插件选择 |
| [Android](Android/README.md) | Android 宿主、资源组包和 APK 插件 |
| [RmlUi](RmlUi/README.md) | JNI 与 libGDX 渲染桥 |
| [UI-Plugin](UI-Plugin/README.md) | 五个独立界面的介绍、构建和安装 |
| [Java-Doc](docs/java-doc.md) | 聚合模块 API 文档；配置位于 `Java-Doc/build.gradle.kts`，注释由各源码模块维护 |
| [Desktop-LwJGL3](Desktop-LwJGL3/README.md) | Slick / libRocket 兼容路径的技术探索 |

- [构建与运行](docs/build.md)
- [架构与 UI 替换](docs/architecture.md)
- [生成 Java-Doc](docs/java-doc.md)

## LWJGL3 技术探索

早期的 LWJGL3 桌面移植保留为普通 Gradle 子模块 `Desktop-LwJGL3`。源码和提交历史已迁入本仓库，原独立远程仓库已删除。[模块说明](Desktop-LwJGL3/README.md)
