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

## 与 libGDX 主线的关系

libGDX 主线使用官方 Desktop/Android backend 管理宿主，通过 Framework 的 `GameClient`、`GameUi`、`UiHost` 和 `GameUiController` 分离业务与界面。该主线不需要以本探索的 Slick 兼容层作为运行宿主。

本项目计划迁入 libGDX 的 `Explorations/LWJGL3`，保留完整 commit 历史和可直接读取的源码，作为独立 Gradle included build。迁移完成后，本项目文档中的“项目根目录”指该子目录；构建、资源和 native 路径也以它为基准。历史保留与迁移后构建需单独核验。

[RmlUi](https://github.com/mikke89/RmlUi) 替换 libRocket 仍在接入。Linux x86 源码编译是 RmlUi 集成目标；本探索当前 Gradle `targets` 仅列出 Windows x64、Windows x86、Linux x64，不能推导出 Linux x86 支持。

## 图片与既有记录

![Windows 11 上的 LWJGL3 运行画面](images/lwjgl3.png)

`images/lwjgl3.png` 是仓库已有实机截图，左侧日志可直接辨认 Windows 11、Java 17、LWJGL 3.4.3 与游戏 1.15，右侧为正在运行的对局。它是 Windows 桌面探索的历史证据，不是本轮新宿主验收截图，也不是 Linux VM 截图。

![旧桌面界面中的中文输入法候选窗](images/chinese-ime.png)

`images/chinese-ime.png` 是仓库已有中文输入示例，可观察聊天框与候选窗；该裁剪图不包含版本和环境日志，不能单独证明全部平台均支持中文输入。

已有菜单与对局帧时间见[测试与排障](testing.md)。这些是旧探索环境下的记录，不能与新 libGDX 宿主性能直接比较。后续新增运行图应同时记录构建修订、系统架构、启动命令与日志。
