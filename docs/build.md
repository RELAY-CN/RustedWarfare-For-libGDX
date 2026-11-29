# 构建与补丁

## 准备原版和 JRE

构建器按 SHA-256 识别原版 `game-lib.jar`。铁锈战争 1.15 有多个发行包，这里支持的文件校验值为
`8a550a37e2d8a5430866090d4e7d5892f9010b47f52a5a09350fc66c620deec9`。

```powershell
Get-FileHash "D:/Games/Rusted Warfare/game-lib.jar" -Algorithm SHA256
```

缺省的游戏目录是 `$HOME/Downloads/Rusted Warfare`。`patchGame` 从这里读取原版 JAR、`libs/` 和桌面版的 JNI 库。打包任务把窗口、OpenGL 和音频绑定换成 LWJGL 3.4.3，保留 libRocket 及其 DLL。

首次构建需要从 Maven Central 取依赖，从 Adoptium 取 Temurin 17.0.21.1+2 的 Windows x64 JRE。已有 Gradle 插件和依赖缓存时，可以用本地 ZIP 离线构建。

```powershell
gradle --offline bundleGame "-PoriginalDir=D:/Games/Rusted Warfare" "-PjreArchive=D:/Downloads/OpenJDK17U-jre_x64_windows_hotspot_17.0.21.1_2.zip"
```

JRE ZIP 的 SHA-256 为 `739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795`。下载中断或校验失败时，先检查 ZIP，再重跑构建。

## 补丁改在哪里

补丁在构建时应用。项目代码位于 `kim.der.relaycn.rwforlwjglc` 下。要查一个类有没有被改过，可以从 `build/runtime/patches.txt` 开始。运行包里也有一份清单，路径是 `META-INF/rw-patches.txt`。

- `patch/GamePatcher.kt` 注册 ASM-Framework 的 mixin，合并游戏、Slick 和运行依赖。补丁如果触及原版 `com/corrodinggames/rts/game/` 或 `com/corrodinggames/rts/gameFramework/j/` 下的类，构建会报错。
- `patch/LegacyBindings.kt` 改写 LWJGL 2 调用。原版窗口和输入方法转到 `compat` 包，OpenGL 扩展字段直接从 LWJGL 3 的 `GLCapabilities` 读取。
- `patch/OffscreenBindings.kt` 处理 Slick 的离屏绘制。子图沿用父图的纹理和绘图上下文。窗口重建后，Slick 通过 `GL.getCapabilities()` 读取当前上下文的扩展信息。
- `runtime/TextureResources.kt` 在渲染线程回收纹理、FBO 和离屏窗口。`runtime/WindowsIme.kt` 连接 Windows 输入法和 libRocket 文本框。鼠标与输入法都使用 GLFW 客户区坐标。

## 两个启动入口

原启动器按类名加载 `com.corrodinggames.rts.java.Main`，这个入口转调 `kim.der.relaycn.rwforlwjglc.bootstrap.Launcher`。`java -jar game-lib.jar` 通过 manifest 直接调用同一个 `Launcher`。引导层使用 Java 8 字节码。

首次启动时，引导层按整个替换包的 SHA-256 创建 `%LOCALAPPDATA%/RustedWarfare-LWJGL3/<SHA-256>/`，在锁内展开 JRE、运行包和 JNI 库，然后启动 Java 17 进程。在 Java 17 的类路径上，`com.corrodinggames.rts.java.Main` 是打过补丁的游戏入口。游戏仍以启动时的工作目录查找素材。

随包许可证在外层 JAR 的 `META-INF/licenses/`、内层 `runtime/game-runtime.jar` 的同名目录和 JRE 的 `legal/` 中。
