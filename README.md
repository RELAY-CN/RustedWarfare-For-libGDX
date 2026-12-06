# Rusted Warfare · libGDX

用 libGDX 运行《铁锈战争》1.15 的桌面和 Android 客户端，复用原版游戏逻辑、地图与素材。两端默认加载 Classic UI 插件，以原版素材呈现菜单，也可选择标准 Scene2D 或 RmlUi 界面。菜单通过 `GameUi` 提供选图、建房、入房、房间配置、聊天、设置、暂停与返回房间等操作。

## 运行画面

Linux x86-64 桌面已从 RmlUi 中文菜单进入单人地图 *Bridges Over Lava*。[菜单截图](docs/images/gdx-rmlui-menu.png)

![Linux 桌面的 Bridges Over Lava 单人对局，可见工程车、建造栏和小地图](docs/images/linux-bridges-over-lava.png)

Android 9 x86-64 模拟器已从 Classic UI 菜单进入单人地图 *1v3 Island*，并验证了返回键暂停和继续对局。安装包名为 `com.corrodinggames.rts.relaycn.libgdx`。

![Android 9 上的 1v3 Island 单人对局和工程车建造栏](docs/images/android-1v3-island.png)

## 文档

- [构建与运行](docs/build.md)
- [架构与 UI 替换](docs/architecture.md)
- [生成 Java-Doc](docs/java-doc.md)

## LWJGL3 技术探索

早期的 LWJGL3 桌面移植保留为普通 Gradle 子模块 `Desktop-LwJGL3`。源码和提交历史已迁入本仓库，原独立远程仓库已删除。[模块说明](Desktop-LwJGL3/README.md)
