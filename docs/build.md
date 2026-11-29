# 构建与补丁

## 构建输入

使用 JDK 25 和 Gradle 9.2.1。`originalDir` 指向铁锈战争 1.15 原版目录，默认取 `$HOME/Downloads/Rusted Warfare`。构建会读取根目录的 `game-lib.jar`、`libs/*.jar` 和目标架构的原生库。已有替换包不能用作下一次构建的原版输入。

受支持的 Windows 和 Linux 发行包使用同一个 `game-lib.jar`，SHA-256 为 `8a550a37e2d8a5430866090d4e7d5892f9010b47f52a5a09350fc66c620deec9`。

```powershell
Get-FileHash "D:/Games/Rusted Warfare/game-lib.jar" -Algorithm SHA256
```

## 选择目标

| Gradle 任务 | `dist/` 下的产物 |
| --- | --- |
| `build` 或 `assemble` | Windows x64 内置版和系统版 |
| `bundleGame` | `game-lib.jar`，含 Windows x64 JRE |
| `bundleSystemJava` | `game-lib-system-java.jar`，Windows x64 |
| `bundleWindowsX86` | `game-lib-windows-x86.jar` |
| `bundleLinuxX64` | `game-lib-linux-x64.jar` |
| `bundleLinuxX86` | 输入齐全时生成 `game-lib-linux-x86.jar` |
| `buildAll` | 上述四个平台的内置版或系统版 |

内置版会从 Adoptium 下载 Temurin 17.0.21.1+2 的 Windows x64 JRE。已有依赖缓存时，可以用本地 JRE ZIP 离线构建。ZIP 的 SHA-256 为 `739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795`。

```powershell
gradle --offline bundleGame "-PoriginalDir=D:/Games/Rusted Warfare" "-PjreArchive=D:/Downloads/OpenJDK17U-jre_x64_windows_hotspot_17.0.21.1_2.zip"
```

Windows 原版目录同时带有 x86 和 x64 DLL。Linux x64 需要 Linux 原版目录中的 `.so`，可直接指定解包后含 `librocketConnector.so` 的目录。

```powershell
gradle bundleWindowsX86 bundleLinuxX64 "-PoriginalDir=D:/Games/Rusted Warfare" "-PnativeDirLinuxX64=D:/Games/RW-Linux"
```

Linux x86 需要 i386 版的 `librocketConnector.so`、`libRocketCore.so.1`、`libRocketControls.so.1` 和 `libRocketDebugger.so.1`。还需要与 LWJGL 3.4.3 对应的 i386 版 `liblwjgl.so`、`libglfw.so`、`liblwjgl_opengl.so`、`libopenal.so` 和 `liblwjgl_stb.so`。已知 Linux 发行包里的 Rocket 都是 ELF64，只有 Steam 库提供了 i386 版本。构建器读取 ELF 头验证架构，缺库时会报出文件名。

```powershell
gradle --continue buildAll "-PoriginalDir=D:/Games/Rusted Warfare" "-PnativeDirLinuxX64=D:/Games/RW-Linux" "-PnativeDirLinuxX86=D:/Games/RW-Linux-i386" "-PlinuxX86LwjglDir=D:/Deps/lwjgl-i386"
```

`--continue` 让其他平台在某一目标失败后继续构建，整条命令仍会返回失败。

## GitHub Actions

每次 push 触发 `Build` 工作流。`portableCheck` 编译启动器、GL 和音频适配层、可独立编译的 ASM 补丁，并测试键盘、帧定时、资源回收和原生库架构选择。要让每次 push 同时生成 Windows x64 双包，在仓库的 Actions secrets 中设置 `RW_BUILD_INPUTS_URL`，值为 runner 可下载的私有 ZIP 地址。ZIP 根目录直接放以下目录。

```text
windows/             game-lib.jar、libs/ 和原版 DLL
linux-x64/           Linux x64 的游戏原生库
linux-x86/           Linux i386 的游戏原生库
lwjgl-linux-x86/     LWJGL 3.4.3 的五个 i386 原生库
```

默认构建只需 `windows/`。在 **Actions → Build → Run workflow** 中勾选 `build_all` 可运行完整矩阵。生成的 JAR 位于本次运行的 `game-bundles` artifact。它们含有打过补丁的游戏代码，能读取该 artifact 的人也能下载这些文件。

## 补丁和启动器

- `patch/GamePatcher.kt` 注册 ASM-Framework mixin 并组装运行包。`build/runtime/patches.txt` 列出 Windows x64 的改动，其他目标的清单位于 `build/runtime/<目标>/`。包内清单是 `META-INF/rw-patches.txt`。触及原版玩法包或网络包中的类会使构建失败。
- `patch/LegacyBindings.kt` 改写 LWJGL 2 调用，`patch/OffscreenBindings.kt` 接管 Slick 的离屏绘制。子图复用父图的纹理与绘图上下文。窗口重建后，从当前 OpenGL 上下文读取扩展信息。
- `patch/DesktopFrameBindings.kt` 将主循环的限帧等待移到交换缓冲区之后，并缩小 libRocket 查找焦点的范围。`runtime/SettingsMenu.kt` 核对主菜单、设置页和过渡页的内容后才启用按钮加载提示。返回设置时仍由原版读取各项配置。
- `runtime/TextureResources.kt` 在渲染线程回收纹理、FBO 和离屏窗口。`patch/BattleroomFontMixin.kt` 在房间文档加载时启用原版的中文字体样式。Windows 的候选窗位置由 `runtime/WindowsIme.kt` 按 GLFW 客户区坐标计算。
- 原版 EXE 通过 `com.corrodinggames.rts.java.Main` 进入引导层，`java -jar` 通过 manifest 进入同一个 `Launcher`。引导类使用 Java 8 字节码，游戏运行包需要 Java 17 或更高版本。项目自己的包名为 `kim.der.relaycn.rwforlwjglc`。

内置 Java 独占游戏目录下的 `jvm_17/`。目录中已有其他安装时，引导层会提示移走该目录。游戏运行包和游戏 JNI 库按替换包的 SHA-256 缓存在 Windows 的 `%LOCALAPPDATA%/RustedWarfare-LWJGL3/` 或 Linux 的 `$XDG_CACHE_HOME/RustedWarfare-LWJGL3/`，Linux 未设置该变量时使用 `~/.cache/`。随包许可证位于外层及内层 JAR 的 `META-INF/licenses/` 和 JRE 的 `legal/`。
