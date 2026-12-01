# LWJGL3 桌面适配

`GamePatcher` 调用 Framework 的 Hook 与组包工具，改写原版 LWJGL 2 绑定。运行时由 LWJGL 3.4.3 提供 GLFW、OpenGL 与 OpenAL。

```text
原版桌面入口 / Slick / libRocket
                ↓
LegacyBindings / OffscreenBindings / LwjglMenuBackend
                ↓
LWJGL3 · GLFW / OpenGL / OpenAL
```

`LegacyBindings` 映射旧调用，`OffscreenBindings` 接管 Slick 离屏绘制，`LwjglMenuBackend` 处理原版菜单焦点、绘制和设置页。构建目标包括 Windows x64、Windows x86、Linux x64。

## 对局与中文输入

![Windows 11 上的 LWJGL3 对局](images/lwjgl3.png)

图中运行环境为 Windows 11、Java 17、LWJGL 3.4.3 和游戏 1.15。

![聊天框与中文输入法候选窗](images/chinese-ime.png)

中文输入法候选窗跟随聊天输入框。渲染、输入与帧时间检查见[测试与排障](testing.md)。
