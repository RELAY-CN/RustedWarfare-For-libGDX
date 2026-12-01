# 构建与补丁

## 构建输入

框架的 `API-Desktop-Hook` 和 `API-Desktop-Tools` 默认从 JitPack 获取，修订固定在 `build.gradle`。本地联调时，在 ASM-Framework 运行 `gradle publishToMavenLocal -PreleaseVersion=local -PunsignedLocal`，在 Framework-Api 运行 `gradle publishToMavenLocal -PasmLocal`，再在本项目的命令中加上 `-PframeworkLocal`。

本项目是独立技术探索，迁入 `Explorations/LWJGL3` 后应从该目录执行以下命令。完整源码与历史的迁移由父项目处理；不能把旧远程地址作为后续构建输入。

使用 JDK 25 和 Gradle 9.2.1。直接运行 `gradle build` 即可。Gradle 从 `libs/1.15/` 读取原版 `game-lib.jar` 和 `libs/*.jar`，从 `libs/natives/<平台-架构>/` 读取对应的 Rocket、Steam 和配套原生库。LWJGL 3 和编译工具从 Maven 下载。

也可以用 `-PoriginalDir=D:/Games/Rusted Warfare` 指定完整的 1.15 原版目录。这时默认从该目录读取 JAR 和原生库，跨平台构建可用 `-PnativeDirLinuxX64` 等参数指定另一套原生库。运行游戏仍需原版素材。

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
| `buildAll` | Windows x64 内置版和系统版、Windows x86 系统版、Linux x64 系统版 |

内置版会从 Adoptium 下载 Temurin 17.0.21.1+2 的 Windows x64 JRE。已有依赖缓存时，可以用本地 JRE ZIP 离线构建。ZIP 的 SHA-256 为 `739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795`。

```powershell
gradle --offline bundleGame "-PoriginalDir=D:/Games/Rusted Warfare" "-PjreArchive=D:/Downloads/OpenJDK17U-jre_x64_windows_hotspot_17.0.21.1_2.zip"
```

Windows x86 和 Linux x64 的依赖也已放在仓库中。以下命令一次生成全部四个 JAR。

```powershell
gradle buildAll
```

## 历史 GitHub Actions 配置

旧远程已删除，本节仅解释仓库保留的 workflow 和产物命名，不提供当前下载入口。新位置的构建与发布需要父项目独立配置、验证。

原 workflow 在 push 时于 Windows runner 上运行 `gradle build`，编译启动器、适配层和补丁，运行测试并检查字节码和原生方法绑定。它将两个 JAR 分别上传为 **Artifacts**；缺少任一预期 JAR 会使构建失败。

| Actions 下载文件 | 对应的本地构建文件 |
| --- | --- |
| `game-lib-runtime_win-x64.jar` | `dist/game-lib.jar` |
| `game-lib_win-x64.jar` | `dist/game-lib-system-java.jar` |

手动运行也默认构建 Windows x64。在 **Actions → Build → Run workflow** 中勾选 `build_all`，还会构建 Windows x86 和 Linux x64，四个 JAR 分别上传。

如需替换仓库里的依赖，可设置 Actions secret `RW_BUILD_INPUTS_URL`，指向包含以下目录的 ZIP。

```text
windows/             game-lib.jar、libs/ 和原版 DLL
linux-x64/           Linux x64 的游戏原生库
```

自定义依赖包用于默认构建时只需 `windows/`。

## 补丁和启动器

- `patch/GamePatcher.kt` 注册 ASM-Framework mixin 并组装运行包。`build/runtime/patches.txt` 列出 Windows x64 的改动，其他目标的清单位于 `build/runtime/<目标>/`。包内清单是 `META-INF/rw-patches.txt`。触及原版玩法包或网络包中的类会使构建失败。
- `patch/LegacyBindings.kt` 改写 LWJGL 2 调用，`patch/OffscreenBindings.kt` 接管 Slick 的离屏绘制。子图复用父图的纹理与绘图上下文。窗口重建后，从当前 OpenGL 上下文读取扩展信息。
- 框架的 `FramePacingMixin` 将限帧交给 LWJGL3，等待在交换缓冲区之后执行。`GamePatcher` 选用框架的菜单补丁，`LwjglMenuBackend` 处理焦点子树、附加绘制和设置页。`SettingsMenu` 核对三个原版 RML 文件后才启用延迟加载；其他页面仍由原版打开。
- `runtime/TextureResources.kt` 在渲染线程回收纹理、FBO 和离屏窗口。房间字体补丁来自 Framework；本项目不维护第二份 `BattleroomFontMixin`。Windows 的候选窗位置由 `runtime/WindowsIme.kt` 按 GLFW 客户区坐标计算。
- 原版 EXE 通过 `com.corrodinggames.rts.java.Main` 进入引导层，`java -jar` 通过 manifest 进入同一个 `Launcher`。引导类使用 Java 8 字节码，游戏运行包需要 Java 17 或更高版本。项目自己的包名为 `kim.der.relaycn.rwforlwjglc`。

内置 Java 独占游戏目录下的 `jvm_17/`。目录中已有其他安装时，引导层会提示移走该目录。游戏运行包和游戏 JNI 库按替换包的 SHA-256 缓存在 Windows 的 `%LOCALAPPDATA%/RustedWarfare-LWJGL3/` 或 Linux 的 `$XDG_CACHE_HOME/RustedWarfare-LWJGL3/`，Linux 未设置该变量时使用 `~/.cache/`。随包许可证位于外层及内层 JAR 的 `META-INF/licenses/` 和 JRE 的 `legal/`。
