# Rusted Warfare · LWJGL3 技术探索

这是《铁锈战争》1.15 桌面版迁往 LWJGL 3.4.3 的一次技术探索。窗口、键鼠输入和音频接入 LWJGL 3，Slick 负责离屏绘制，菜单沿用 libRocket。

![Windows 11 上的 LWJGL3 游戏运行截图，左侧日志显示 LWJGL 3.4.3](docs/images/lwjgl3.png)

![Windows 中文输入法候选窗跟随游戏聊天输入框](docs/images/chinese-ime.png)

Windows 聊天框支持中文输入，候选窗随输入框和界面缩放移动。

原独立远程仓库已删除，源码和提交历史已迁入 [libGDX 项目](../README.md)。从仓库根目录运行 `gradle :Desktop-LwJGL3:portableCheck` 可检查这个 Gradle 子模块的原生库链接与补丁。

- [架构与功能](docs/architecture.md)
- [本地安装与平台选择](docs/install.md)
- [构建与补丁](docs/build.md) · [测试与排障](docs/testing.md)
- [生成 Java-Doc](docs/java-doc.md)
