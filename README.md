# Rusted Warfare · libGDX

用 libGDX 承载《铁锈战争》1.15 的桌面和 Android 客户端，复用原版游戏逻辑、地图与素材，将菜单通过 `GameUi` 与游戏业务分开。

![Linux 桌面的 Bridges Over Lava 单人对局，可见工程车、建造栏和小地图](docs/images/linux-bridges-over-lava.png)

Linux 桌面从 RmlUi 中文菜单开局，地图为 *Bridges Over Lava*。

桌面由官方 `Lwjgl3Application` 创建窗口，Android 由官方 `AndroidApplication` 管理 EGL、触摸与生命周期。两端已实现引擎 renderer/client；共用绘图与默认 Scene2D 界面位于 `Core`。

- **可替换界面**：默认 Scene2D，也可通过 `GameUiFactory` 选择 RmlUi。
- **游戏操作**：单人选图、建房与入房、房间配置、聊天、设置、暂停与返回房间均有界面和命令适配。
- **RmlUi**：JNI 桥可编译为 Linux x86 或 x86-64 动态库。桌面菜单通过同一套游戏命令选择地图并开局。

- [构建与运行](docs/build.md)：环境、本地框架依赖、桌面打包、Android 输入参数。
- [架构与 UI 替换](docs/architecture.md)：模块职责、帧循环与 `GameUiFactory`。
- [生成 Java-Doc](docs/java-doc.md)：聚合 `Core`、`Desktop`、`Android` 的 API 文档。

![Android 9 上的 1v3 Island 单人对局和工程车建造栏](docs/images/android-1v3-island.png)

Android 使用 Scene2D 选图，返回键打开暂停菜单。安装包名为 `com.corrodinggames.rts.relaycn.libgdx`。

[Desktop-LwJGL3](Desktop-LwJGL3/README.md) 是早期桌面移植的技术探索。独立仓库已删除，源码现为普通 Gradle 子模块，旧提交可在本仓库查看。
