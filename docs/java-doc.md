# Java-Doc

`Java-Doc` 是独立的 Dokka 聚合子项目，通过 `dokka(project(":"))` 读取根项目的文档产物。本仓库继续以 LWJGL 3 桌面适配为目标。

## 生成文档

使用 JDK 25 和 Gradle 9.2.1，在仓库根目录运行：

```powershell
gradle :Java-Doc:dokkaGenerateHtml "-PoriginalDir=D:/Games/Rusted Warfare"
```

原版 1.15 的 `game-lib.jar` 和 `libs/*.jar` 用于源码分析。若已按默认布局放入 `libs/1.15/`，可省略 `-PoriginalDir`。框架依赖的获取方式见[构建输入](build.md#构建输入)；只有已将框架及其依赖发布到 Maven Local 时，才使用 `-PframeworkLocal`：

```powershell
gradle :Java-Doc:dokkaGenerateHtml -PframeworkLocal "-PoriginalDir=D:/Games/Rusted Warfare"
```

完成后用浏览器打开 `Java-Doc/pages/snapshot/index.html`。聚合页链接到 `rusted-warfare-lwjgl3/` 模块，可以按包浏览桌面适配层，也可以搜索窗口或音频实现的类名。文档覆盖根项目的主源码集，不包含独立的 `bootstrap`、`patcher` 和测试源码集。

根项目的 `dokkaGenerateHtml` 使用 Dokka 默认输出目录；需要上述发布目录时，应运行带 `:Java-Doc:` 前缀的任务。

## 最小验证

以下命令生成文档、运行现有便携测试，并检查主源码和补丁工具的编译：

```powershell
gradle :Java-Doc:dokkaGenerateHtml portableCheck classes patcherClasses -PframeworkLocal "-PoriginalDir=D:/Games/Rusted Warfare"
```

这组任务不启动游戏，也不执行 `nativeSmoke` 或完整发行包构建。便携测试报告位于 `build/reports/tests/portableCheck/index.html`；窗口、音频和真实对局验证见[测试与排障](testing.md)。

`Java-Doc/` 中只跟踪 `build.gradle.kts`。`pages/snapshot/` 和子项目的 `build/` 均由 Git 忽略，不应加入提交。
