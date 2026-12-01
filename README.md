# Rusted Warfare · LWJGL3 技术探索

将《铁锈战争》1.15 桌面版的窗口、输入、OpenGL 和音频接到 LWJGL 3.4.3。

![Windows 11 上的 LWJGL3 对局](docs/images/lwjgl3.png)

窗口与输入使用 GLFW，绘制和音频使用 OpenGL、OpenAL。兼容层保留 Slick 离屏绘制与原版 libRocket 界面，提供中文输入法、限帧和资源回收。

- [架构与功能](docs/architecture.md)
- [安装与平台选择](docs/install.md)
- [构建与补丁](docs/build.md) · [测试与排障](docs/testing.md)
- [生成 Java-Doc](docs/java-doc.md)
