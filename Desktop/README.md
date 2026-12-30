# Desktop

主线 libGDX 桌面宿主，负责窗口、输入、音频、原版引擎适配和外部插件选择。依赖 Core、Framework Desktop Hook 和 libGDX LWJGL3 backend，运行入口为 `DesktopLauncher`。

[项目概览](../README.md) · [桌面构建](../docs/build.md#desktop) · [UI 插件](../UI-Plugin/README.md)

![桌面宿主驱动游戏引擎、共用绘图层与插件 UI](../docs/images/architecture.svg)

## 构建与运行

准备完整的 1.15 游戏目录，包含 `game-lib.jar`、`libs/android.jar`、`libs/android-platform-lib.jar` 与素材。Gradle 从 JitPack 解析固定版本的 Framework API。从仓库根目录执行。

```shell
gradle :Desktop:bundleGame "-PoriginalDir=/games/Rusted Warfare"
```

产物为 `Desktop/build/dist/game-lib.jar`。将它放入游戏目录副本，使用 Java 17+ 从该目录运行 `java -jar game-lib.jar`。组包由 Framework `HostedGameCli` 执行，地图、字体和音频继续从游戏目录读取。

仅面向 Windows x64 时，将上面的任务换成 `:Desktop:bundleWindowsX64`。它先构建通用包，再裁去其他平台的原生库，输出 `Desktop/build/dist/game-lib-windows-x64.jar`。使用 64 位 Java 运行 `java -jar game-lib-windows-x64.jar`，UI 插件仍单独安装。

缺插件时，启动窗口显示 libGDX 安装和选择页，支持拖入 JAR、粘贴路径和 Tab/Enter 操作；校验通过后在同一窗口进入游戏。默认插件目录为游戏 JAR 同级 `plugins/`，可用 `rw.plugins` 指定其他目录。`rw.ui` 选择界面，默认 ID 为 `rmlui`。`game-all.jar` 自带五种界面，外置同 ID 插件可以替换内嵌版本。

## 全图视角

桌面启动时在 `-jar` 前加 `-Drw.fullMap=true`，对局会按可用窗口大小居中显示整张地图，远景保留单位贴图和当前玩家的战争迷雾。此配置默认关闭，`ai-agent` 界面默认开启。可用 `-Drw.fullMap=false` 恢复自由缩放。开启时全地图视频也保留单位贴图。

## 全地图视频

在 GL 线程暂停本地对局后，调用 `DesktopGameApplication.mapVideo(fps, bitrateKbps)`。用 `use` 管理导出器，在每个采样 tick 调用 `writeFrame()`，最后调用 `finish()` 取得临时 MP4 的路径。调用者负责移动或删除成品。提前关闭会丢弃未完成的视频。采样期间保持窗口尺寸固定。

宿主按地图比例缩放世界，显示双方单位，叠加插件 UI，采样后恢复玩家视角和迷雾。需要支持 `libx264` 的 FFmpeg，可设置 `RW_FFMPEG` 为可执行文件路径，默认从 `PATH` 查找。视频使用 H.264、CRF 24 和两秒 VBV 缓冲，`bitrateKbps` 为 100–20000 的码率上限。每秒 60 tick 的对局每 4 tick 采样一次时传 `fps=15.0`。

## 源码入口

`src/main/kotlin/kim/der/relaycn/rwgdx/host/` 下的 `DesktopLauncher` 启动窗口，`DesktopGameApplication` 装配客户端与渲染器，`DesktopPluginLoader` 管理插件加载。界面功能与内容能力仍随五模块整合推进，运行状态见根 README。
