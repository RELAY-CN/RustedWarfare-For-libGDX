# Rusted Warfare · LWJGL3 技术探索

将《铁锈战争》1.15 桌面版的窗口、输入、OpenGL 和音频接到 LWJGL 3.4.3，保留旧桌面调用的兼容适配，用于研究引擎迁移、离屏绘制和资源释放。

![Windows 11 上的 LWJGL3 游戏运行截图，左侧日志显示 LWJGL 3.4.3](docs/images/lwjgl3.png)

Windows 11 上的游戏画面，左侧日志显示 LWJGL 3.4.3。

![Windows 中文输入法候选窗跟随游戏聊天输入框](docs/images/chinese-ime.png)

Windows 中文输入法：聊天框显示选中的汉字，候选窗跟随输入框和界面缩放。

模块包含旧 LWJGL 调用映射、Slick 离屏绘制、设置菜单优化、限帧与音频资源回收，保留原版 libRocket 界面。这是 LWJGL3 技术探索，作为普通 Gradle 子模块构建。

原 LWJGL3 项目的源码和提交历史保存在 Desktop-LwJGL3，原远程仓库已删除。

从 libGDX 仓库根目录运行 `gradle :Desktop-LwJGL3:portableCheck -PframeworkLocal`。模块的插件、依赖仓库、CI 和 Java-Doc 统一由根项目管理，构建产物位于 `Desktop-LwJGL3/build/`。此源码子模块不需要 `git submodule update`。

- [架构与功能](docs/architecture.md)
- [本地安装与平台选择](docs/install.md)
- [构建与补丁](docs/build.md) · [测试与排障](docs/testing.md)
- [生成 Java-Doc](docs/java-doc.md)
