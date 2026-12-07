# Java-Doc

用 Dokka 聚合平台宿主、Core、RmlUi、五个 UI 插件和 LWJGL3 技术探索模块的 API 文档，便于追踪宿主、插件和绘图边界。

[项目概览](../README.md) · [完整生成说明](../docs/java-doc.md) · [模块架构](../docs/architecture.md)

![宿主、Core 与插件的文档覆盖范围](../docs/images/architecture.svg)

## 生成

需要 JDK 25、Gradle 9.2.1、桌面原版目录、Android 游戏类 JAR、原版 APK、SDK Platform 35 和资源工具。先按构建指南发布本地依赖，再从仓库根目录执行。

```shell
gradle :Java-Doc:dokkaGenerateHtml -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare" "-PoriginalAndroidJar=/games/android-1.15.jar" "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

浏览器打开 `Java-Doc/pages/snapshot/index.html`。聚合模块在本目录 `build.gradle.kts` 声明，源码注释由对应模块维护。Build Tools 版本与离线 Apktool 配置见完整生成说明。
