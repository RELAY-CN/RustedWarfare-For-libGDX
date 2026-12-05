# Java-Doc

生成聚合文档需要 JDK 25、Gradle 9.2.1、桌面原版目录、Android 游戏类 JAR、原版 APK 和 SDK Platform 35。Android 资源任务还需要 Build Tools 35.0.0 和 Apktool 2.12.1。[构建与运行](build.md)

按构建文档发布本地 Framework 和 ASM-Framework 后，从仓库根目录运行以下命令。

```shell
gradle :Java-Doc:dokkaGenerateHtml -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare" "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

打开 `Java-Doc/pages/snapshot/index.html` 查看 `Core`、`Desktop`、`Android`、`RmlUi`、`Plugin-ClassicUi` 和 `Desktop-LwJGL3` 的 API 文档。

Build Tools 目录名不同时传入 `-PandroidBuildTools=<目录名>`。离线时可用 `-PapktoolJar=<路径>` 指定本地 Apktool。
