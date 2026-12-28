# LWJGL3 探索的范围

本项目保留《铁锈战争》1.15 桌面代码的兼容迁移方案。`GamePatcher` 调用 Framework 的 hook 与组包工具，改写原来的 LWJGL 2 绑定；运行时由 LWJGL 3.4.3 提供 GLFW、OpenGL 与 OpenAL。

```text
原版桌面入口 / Slick / 原版 RML 界面
                ↓ 字节码适配
LegacyBindings / OffscreenBindings / LwjglMenuBackend
                ↓
LWJGL3 · GLFW / OpenGL / OpenAL
```

`LegacyBindings` 负责旧调用映射，`OffscreenBindings` 处理 Slick 离屏绘制。`LwjglMenuBackend` 仍导入 `com.LibRocket`，调用焦点、绘制和设置页优化；它不是 RmlUi 的完整替代实现。

## Gradle 模块

`Desktop-LwJGL3` 是普通 Gradle 子模块。本文档中的“仓库根目录”指 libGDX 根目录；执行任务时使用 `:Desktop-LwJGL3:` 前缀。原版输入保留在模块的 `libs/`，构建产物写入模块的 `build/`。Gradle 缓存、CI 和 Java-Doc 由根项目管理。

本模块提供 Windows x64、Windows x86、Linux x64 构建目标。libGDX 的 RmlUi 实现位于独立的 `RmlUi` 模块，平台矩阵与原生构建要求见 [RmlUi README](../../RmlUi/README.md)，具体用法见[根项目构建文档](../../docs/build.md#选择界面)。

## 图片与既有记录

![Windows 11 上的 LWJGL3 运行画面](images/lwjgl3.png)

`images/lwjgl3.png` 为已有 Windows 11 游戏截图，左侧显示 Java 17、LWJGL 3.4.3 与游戏 1.15，右侧为对局画面。

![旧桌面界面中的中文输入法候选窗](images/chinese-ime.png)

`images/chinese-ime.png` 为已有 Windows 中文输入法示例，展示聊天框与候选窗。

菜单与对局帧时间见[测试与排障](testing.md)，测量环境与样本数随表列出。
