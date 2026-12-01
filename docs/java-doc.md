# Java-Doc

使用 JDK 25、Gradle 9.2.1，准备[构建教程](build.md)所述的桌面原版目录、Android 游戏类 JAR、原版 APK 与 SDK Platform 35，在仓库根目录运行。Android 的资源任务还需要 Build Tools 35.0.0 和 Apktool 2.12.1：

```shell
gradle :Java-Doc:dokkaGenerateHtml -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare" "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

`-PframeworkLocal` 要求先发布本地 Framework 及 ASM-Framework。完成后用浏览器打开 `Java-Doc/pages/snapshot/index.html`。首页聚合 `Core`、`Desktop`、`Android`、`RmlUi` 和 `Desktop-LwJGL3`；共用绘图与默认 UI 位于 `Core`，宿主入口分列于两个平台模块。技术探索模块不再保留自己的 `Java-Doc` 子项目。

Build Tools 目录名不同时传入 `-PandroidBuildTools=<目录名>`；离线时按构建教程提供 `-PapktoolJar=<路径>`。输出目录为生成物，不应作为源码提交。
