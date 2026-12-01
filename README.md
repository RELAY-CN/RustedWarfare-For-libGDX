# Rusted Warfare · LWJGL3 技术探索

将《铁锈战争》1.15 桌面版的窗口、输入、OpenGL 和音频接到 LWJGL 3.4.3，保留旧桌面调用的兼容适配，用于研究引擎迁移、离屏绘制和资源释放。

![Windows 11 上的 LWJGL3 游戏运行截图，左侧日志显示 LWJGL 3.4.3](docs/images/lwjgl3.png)

仓库已有截图记录了 Windows 11 下的 LWJGL 3.4.3 对局；它不代表 libGDX 新宿主、Android 或 Linux x86 的运行结果。图片来源与边界见[架构说明](docs/architecture.md)。

本探索将连同完整提交历史迁入 libGDX 项目的 `Explorations/LWJGL3`，作为独立 Gradle included build 保留完整源码。桌面与 Android 的主线客户端由 libGDX 承载；这里继续记录 Slick/libRocket 兼容路径的技术积累。主线的 RmlUi 替换正在接入，本探索尚不能宣称完成该迁移。

- [架构与主线关系](docs/architecture.md)
- [本地安装与平台选择](docs/install.md)
- [构建与补丁](docs/build.md) · [测试与排障](docs/testing.md)
- [生成 Java-Doc](docs/java-doc.md)
