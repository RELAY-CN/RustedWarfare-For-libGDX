# 构建与补丁

## 构建输入

框架的 `API-Desktop-Hook` 和 `API-Desktop-Tools` 默认从 JitPack 获取，修订统一固定在 libGDX 根目录的 `build.gradle`。本地联调时，在 ASM-Framework 运行 `gradle publishToMavenLocal -PreleaseVersion=local -PunsignedLocal`，在 Framework-Api 运行 `gradle publishToMavenLocal -PasmLocal`，再在本项目的命令中加上 `-PframeworkLocal`。

`Desktop-LwJGL3` 是 libGDX 仓库中的技术探索模块。以下命令均从 libGDX 仓库根目录执行，通过 `:Desktop-LwJGL3:` 选择任务；模块没有独立的 `settings.gradle`、Gradle 缓存或 CI 配置。

使用 JDK 25 和 Gradle 9.2.1 或更高版本。当前注解迁移需先按上文发布本地框架，然后运行 `gradle :Desktop-LwJGL3:build -PframeworkLocal`。Gradle 从 `Desktop-LwJGL3/libs/1.15/` 读取原版 `game-lib.jar` 和 `libs/*.jar`，从 `Desktop-LwJGL3/libs/natives/<平台-架构>/` 读取对应的 Rocket、Steam 和配套原生库。LWJGL 3 和编译工具从 Maven 下载。

也可以用 `-PoriginalDir=D:/Games/Rusted Warfare` 指定完整的 1.15 原版目录。这时默认从该目录读取 JAR 和原生库，跨平台构建可用 `-PnativeDirLinuxX64` 等参数指定另一套原生库。运行游戏仍需原版素材。

受支持的 Windows 和 Linux 发行包使用同一个 `game-lib.jar`，SHA-256 为 `8a550a37e2d8a5430866090d4e7d5892f9010b47f52a5a09350fc66c620deec9`。

```powershell
Get-FileHash "D:/Games/Rusted Warfare/game-lib.jar" -Algorithm SHA256
```

## 选择目标

以下任务名均加 `:Desktop-LwJGL3:` 前缀，产物统一位于 `Desktop-LwJGL3/build/dist/`。

| Gradle 任务 | 产物 |
| --- | --- |
| `build` 或 `assemble` | Windows x64 内置版和系统版 |
| `bundleGame` | `game-lib.jar`，含 Windows x64 JRE |
| `bundleSystemJava` | `game-lib-system-java.jar`，Windows x64 |
| `bundleWindowsX86` | `game-lib-windows-x86.jar` |
| `bundleLinuxX64` | `game-lib-linux-x64.jar` |
| `buildAll` | Windows x64 内置版和系统版、Windows x86 系统版、Linux x64 系统版 |

内置版会从 Adoptium 下载 Temurin 17.0.21.1+2 的 Windows x64 JRE。已有依赖缓存时，可以用本地 JRE ZIP 离线构建。ZIP 的 SHA-256 为 `739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795`。

```powershell
gradle --offline :Desktop-LwJGL3:bundleGame -PframeworkLocal "-PoriginalDir=D:/Games/Rusted Warfare" "-PjreArchive=D:/Downloads/OpenJDK17U-jre_x64_windows_hotspot_17.0.21.1_2.zip"
```

Windows x86 和 Linux x64 的依赖也已放在仓库中。以下命令一次生成全部四个 JAR。

```powershell
gradle :Desktop-LwJGL3:buildAll -PframeworkLocal
```

## GitHub Actions

工作流位于仓库根目录的 `.github/workflows/desktop-lwjgl3.yml`，任务名称为 **Desktop-LwJGL3**。构建结果以该仓库 Actions 中对应提交的实际运行记录为准。

工作流默认在 Windows runner 上执行 `gradle :Desktop-LwJGL3:build`，编译启动器、适配层和补丁，运行测试并检查字节码和原生方法绑定。两个 JAR 分别上传为 **Artifacts**；缺少任一预期 JAR 会使构建失败。

当前离屏注解迁移依赖尚未发布的 inline RETURN ordinal 修复；默认 CI 的远端框架固定版本尚未更新，
因此本轮本地验证不代表上述 CI 已可用。发布框架并更新根项目固定版本后，才能恢复不带 `-PframeworkLocal` 的构建。

| Actions 下载文件 | 对应的本地构建文件 |
| --- | --- |
| `game-lib-runtime_win-x64.jar` | `Desktop-LwJGL3/build/dist/game-lib.jar` |
| `game-lib_win-x64.jar` | `Desktop-LwJGL3/build/dist/game-lib-system-java.jar` |

手动运行也默认构建 Windows x64。在 **Actions → Desktop-LwJGL3 → Run workflow** 中勾选 `build_all`，还会构建 Windows x86 和 Linux x64，四个 JAR 分别上传。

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

### 离屏补丁的注解边界

`OffscreenMixins` 在原版类上局部应用注解，再交给 `LegacyBindings` 做 LWJGL 2→3 类型映射。
它不写共享 `AsmRegistry`，与 Framework 的通用补丁、菜单补丁保持原有执行顺序。

| 原版行为 | 注解实现 |
| --- | --- |
| `InternalTextureLoader.getTexture(ImageData,int)` 创建纹理 | `GeneratedTextureFactory` 用 `@Redirect(NEW)` 创建可持有离屏上下文的 `GeneratedTexture`；要求恰好一次匹配 |
| `SlickCallable.leaveSafeBlock()` 保留上一纹理 | `@AsmInject(RETURN, ordinal=1, inline=true)` 在恢复绑定后的第二个返回点清空 `@Shadow lastUsed`；第一个早退不改 |
| `GraphicsFactory` 缓存旧上下文 | `@Overwrite` 改为读取当前 `GL.getCapabilities()`，`@AsmDelete` 删除失效缓存字段 |
| 游戏纹理类在 Finalizer 线程释放 GL | `@AsmDelete("finalize()V")` 删除释放入口，继续由渲染线程回收 |

Mixin 使用 Kotlin `object`，静态 handler 标注 `@JvmStatic`。`@JvmField @field:Shadow` 生成直接静态字段写入，
字段类型使用原版 `Texture?`，不会把 Kotlin getter/setter 当成目标字段。`inline=true` 是框架复制字节码的选项，
不需要 Kotlin `inline fun`。只有 NEW handler 保留运行期调用，因此放在 `src/main` 随包发布；
其余复制体和删除声明放在 `src/patcher`。补丁工具的编译 classpath 包含原版 Slick，运行包仍由 `bundled` 和 `main.output` 组装。

此迁移需要支持 **inline RETURN ordinal** 的 ASM-Framework。依赖尚未发布时，按本页开头先发布两个框架的本地版本，
然后使用 `-PframeworkLocal`；默认远端固定版本需在框架发布后更新，不能省略该本地开关。

`OffscreenBindings` 保留 FBO 分配后的即时登记与销毁替换：它要同时读取私有 FBO 字段和外围 `this`，
且登记必须先于可能抛异常的附件检查，当前专用 Redirect 无法直接表达这个绑定。
`LegacyBindings` 的类型、描述符和调用操作码联动继续使用 `ClassRemapper`。

```bash
gradle :Desktop-LwJGL3:portableCheck :Desktop-LwJGL3:verifyLinkage :Desktop-LwJGL3:verifySystemBytecode -PframeworkLocal
gradle :Desktop-LwJGL3:nativeSmoke -PframeworkLocal
```

`nativeSmoke` 使用真实转换后的运行包，检查纹理子类、早退保持、恢复绑定后清理、Finalizer/缓存字段删除、
窗口重建后的 capabilities，以及已有纹理/FBO 回收路径；需要可用的 OpenGL 和音频设备。
