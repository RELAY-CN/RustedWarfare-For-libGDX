# Rusted Warfare · libGDX

桌面和 Android 共用 `core` 中的 libGDX GL20 渲染实现。桌面保留 Slick 的窗口、固定管线和 libRocket，手机保留原版的 GameViewOpenGL 和 Android Activity。框架将已适配的渲染调用交给该平台的 GL20 实现。

## 桌面 1.15

准备完整的原版安装目录，在 JDK 17 或更高版本和 Gradle 9.2.1 下构建。Windows 与 Linux 使用同一个游戏 JAR，运行时各自使用原版对应平台的动态库。

```shell
gradle :desktop:bundleGame "-PoriginalDir=/games/Rusted Warfare"
```

构建结果是 `desktop/build/dist/game-lib.jar`。放入游戏目录的副本后，从该目录运行 `java -Djava.library.path=. -jar game-lib.jar`。系统 Java 要能加载与自身架构相同的原版原生库。

## Android 1.15-ZX

安装 Android SDK Platform 35 和 Build Tools 35.0.0。使用包名为 `com.corrodinggames.rts.zx`、SHA-256 为 `7a4d5b042e2f07529ac041e06000efa6387dd8694ec3d128ec48e0604c467dda` 的 APK。

```shell
gradle :android:bundleDebug "-PoriginalApk=/games/RustedWarfare-1.15.apk" "-PandroidSdk=/opt/android-sdk"
```

产物在 `android/build/outputs/rusted-warfare-libgdx-debug.apk`。调试签名存放在本机的 `android/build/signing/`。安装到测试设备时，Android 会检查已有同包名应用的签名。

依赖默认从 JitPack 按提交版本解析。本地联调时，先将 ASM-F 发布为 `local`，在 Framework-Api 运行 `gradle publishToMavenLocal -PasmLocal`，再在上面的命令中加 `-PframeworkLocal`。
