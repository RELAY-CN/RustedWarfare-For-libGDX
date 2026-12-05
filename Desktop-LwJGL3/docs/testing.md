# 测试与排障

本页介绍 LWJGL3 子模块的链接检查、渲染测试、帧时间测量与常见问题。
当前离屏注解迁移需要本地框架版本；先按[构建说明](build.md#构建输入)发布，再使用下面的 `-PframeworkLocal` 命令。

## 启动和 Java

在 Windows 上从 libGDX 仓库根目录运行以下命令，把原版素材和构建结果复制到根目录的 `.cache/Desktop-LwJGL3/test-game/`。原版附带的 JVM、存档和录像会跳过。

```powershell
gradle :Desktop-LwJGL3:copyTestGame -PframeworkLocal "-PoriginalDir=D:/Games/Rusted Warfare"
Push-Location .cache/Desktop-LwJGL3/test-game
java -jar game-lib.jar
Pop-Location
```

启动日志中，`[LWJGL3] ASM-Framework patches active` 后面是游戏进程实际使用的 Java 版本和路径。内置版应指向游戏目录的 `jvm_17`。系统版可分别用指定 JDK 的 `bin/java` 和原版 EXE 启动，核对两次日志。运行 Windows x86 包需要 32 位 Java，即使 Windows 本身是 64 位也一样。

找不到 RML、字体或地图时，检查工作目录下有没有 `assets/` 和 `res/`。若报 `Cannot create OpenGL window`，检查驱动能否提供 OpenGL 2.1 兼容上下文。Windows 上也可以用对应位数的 Mesa 排查驱动问题。

```powershell
java "-Drw.openglLibrary=D:/Mesa/x64/opengl32.dll" -jar game-lib.jar
```

## 窗口、渲染和声音

`bundleGame` 会运行单测、检查 LWJGL 方法与字段，并校验补丁类。要实际创建 OpenGL 和 OpenAL 上下文，运行 `nativeSmoke`。它按运行 Gradle 的宿主平台选择原生库。在 Linux x64 上可通过 `-PnativeDirLinuxX64` 指向 Linux 游戏的原生库目录。

```powershell
gradle :Desktop-LwJGL3:nativeSmoke -PframeworkLocal "-PoriginalDir=D:/Games/Rusted Warfare"
```

测试覆盖窗口大小、鼠标坐标、上下文重建、纹理重载、离屏子图与 FBO、音频管道关闭、OpenAL 资源回收和帧定时。GLFW 能枚举到显示器时还会切换独占全屏。无声卡环境可以使用 OpenAL Soft 的空设备。
离屏注解回归还检查 NEW 重定向得到的纹理子类、早退分支不清状态、恢复绑定后 Shadow 字段清零，
以及失效缓存字段和 Finalizer 的删除。

```powershell
gradle :Desktop-LwJGL3:nativeSmoke -PframeworkLocal "-PoriginalDir=D:/Games/Rusted Warfare" "-PtestNullAudio=true" "-PtestOpenGL=D:/Mesa/x64/opengl32.dll"
```

空设备只适合检查音频调用和资源释放。要核对混音输出，可用 OpenAL Soft 的 wave 驱动录制主菜单音乐，或接上扬声器试听。

Mesa 默认后端若在 FBO 创建时退出，可显式选择 CPU 渲染器 `llvmpipe`。以下为 Bash/Git Bash 命令；
`opengl32.dll` 及其配套 `libgallium_wgl.dll` 应来自同一安装目录。

```bash
GALLIUM_DRIVER=llvmpipe gradle :Desktop-LwJGL3:nativeSmoke -PframeworkLocal \
  -PtestOpenGL=D:/Mesa/x64/opengl32.dll -PtestNullAudio=true
```

2026-12-05 在 Java 17、llvmpipe 和空音频设备下通过上述 smoke；GLFW 未检测到显示器，全屏检查被跳过。

## 菜单帧时间

在 Windows x64 上用 Temurin 17、Mesa 软件渲染和 800 × 600 窗口测试。两版都使用中文、相同的设置文件和 `-nobackground -nomusic`。按旧版、新版、新版、旧版的顺序各启动一次。每次从主菜单点击「设置」24 次，中间返回主菜单。计时从 libRocket 收到鼠标点击开始，到 GLFW 交换缓冲区返回为止。

| 测量项 | 样本数（每版） | 优化前，中位 / P95 | 优化后，中位 / P95 |
| --- | ---: | ---: | ---: |
| 再次点击到出现反馈 | 46 次 | 32.9 / 41.7 ms | 9.5 / 14.0 ms |
| 再次点击到完整设置页 | 46 次 | 573.9 / 601.3 ms | 546.9 / 579.5 ms |
| 停留在设置页的帧间隔 | 768 帧 | 5.69 / 11.17 ms | 4.68 / 7.31 ms |

优化前的反馈是原版过渡页，优化后是设置按钮上的 `...`。两次首次打开完整设置页分别用了 1.35、1.32 秒，优化后为 1.38、1.35 秒。首次加载中文字形和原生 RML 仍会有长帧。表中记录的是软件渲染下的换帧时间，显示器扫描输出的时间没有计入。

## 单人对局帧时间

同一环境下打开 Big Island (2p)，镜头缩放固定为 1.0。主菜单显示 60 帧后开局，跳过对局最初的 120 帧，再记录 1,800 个换帧间隔。新旧版各运行两次，每版共 3,600 帧。

| 换帧间隔 | 优化前 | 优化后 |
| --- | ---: | ---: |
| 中位数 | 13.55 ms | 14.29 ms |
| P95 | 22.04 ms | 19.76 ms |

这张地图上，较慢的帧用时下降，中位帧用时增加了 0.74 ms。另一次测试在主菜单刚加载时立即开局，旧包在 `Graphics.clearWorldClip()` 处崩溃。修复包进入同一地图后记录到了完整的 1,800 帧。

## 房间首次输入中文

1. 用原版 1.15 建房，从改版客户端加入。第一次点击聊天输入框，切到中文输入法，输入拼音并选词上屏。
2. **先别按回车。** 保持焦点，确认刚选的中文已经画在输入框里。这一步能复现旧版「能发出去，框内却是空白」的问题。
3. 按回车，确认输入框清空、聊天记录中只出现一次。点到别处，再回到同一个框输入第二条消息。改变窗口大小或 UI 缩放后，再核对候选窗位置。

自动回归可向游戏窗口提交 Unicode 字符，再从 OpenGL 帧缓冲截取输入框，与首次输入前的区域比较。直接读取文本框的 `value` 无法判断文字是否画出来。输入法的候选翻页、选词手感和候选窗位置仍需在桌面上检查。

## 原版联机

让改版与原版 1.15 使用同一地图和模组，依次交换房主与客户端。开局后下达移动命令，等两端经过多轮同步校验，检查单位位置、失步次数和重同步记录。构建器同时禁止改写原版玩法包 `com/corrodinggames/rts/game/` 和网络包 `com/corrodinggames/rts/gameFramework/j/`。
