# Rusted Warfare · libGDX

用 libGDX 运行《铁锈战争》1.15 的桌面和 Android 客户端，复用原版游戏逻辑、地图与素材。`UI-Plugin/` 提供五个独立界面模块：libRocket、RmlUi-libRocket、MaterialDesign、HumanInterfaceGuidelines 和 FluentDesign，默认选择 `rmlui`。游戏启动页负责安装和选择外部插件，界面通过 Framework 的 `GameUi`、`GameClient` 和 `GameContent` 接入业务。

五模块正在整合。原版文档脚本、完整内容能力和跨平台运行仍需验证，下面的运行截图记录此前客户端的实测状态。

## 运行画面

Linux x86-64 桌面已从 RmlUi 中文菜单进入单人地图 *Bridges Over Lava*。[菜单截图](docs/images/gdx-rmlui-menu.png)

![Linux 桌面的 Bridges Over Lava 单人对局，可见工程车、建造栏和小地图](docs/images/linux-bridges-over-lava.png)

Android 9 x86-64 模拟器已从 Classic UI 菜单进入单人地图 *1v3 Island*，并验证了返回键暂停和继续对局。安装包名为 `com.corrodinggames.rts.relaycn.libgdx`。

![Android 9 上的 1v3 Island 单人对局和工程车建造栏](docs/images/android-1v3-island.png)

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
