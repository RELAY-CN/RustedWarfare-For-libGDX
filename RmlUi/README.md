# RmlUi

RmlUi 与 libGDX 之间的渲染和 JNI 桥，传递几何、纹理、裁剪、输入、文档事件和 DOM 操作。两个 Android 原版界面插件共用[触控菜单](src/main/kotlin/kim/der/relaycn/rwgdx/originalrml/AndroidMenu.kt)和[移动文档](src/main/resources/rw-mobile/)，各自打包所需的类、资源与原生库。

[项目概览](../README.md) · [原版文档插件](../UI-Plugin/RmlUi-libRocket/README.md) · [原生构建](../docs/build.md#选择界面)

![RmlUi 通过独立 JNI 绘图路径接入 libGDX 宿主](../docs/images/architecture.svg)

## 代码与线程边界

`src/main/kotlin/kim/der/relaycn/rwgdx/rmlui/` 下的 `RmlNative` 声明 JNI 方法，`RmlRenderer` 管理文档句柄与绘图资源，`RmlCallbacks` 接收原生回调。`Native/RmlBridge.cpp` 使用 C++17，默认链接 RmlUi Core。Android 的 libRocket 插件编译同一份 JNI 源码，使用自己的[引用计数与几何适配](../UI-Plugin/libRocket/Native/RocketMobile.h)。

JNI 只传值与资源句柄，调用限定在同一渲染线程。脚本事件在 JNI 返回后执行，以避免原生上下文重入与销毁冲突。

## 构建与加载

准备 CMake 3.24+、C/C++ 工具链与桌面 JNI 头文件，在仓库根目录执行。

```shell
gradle :RmlUi:buildNative
gradle :UI-Plugin:RmlUi-libRocket:bundleDesktop
```

原生输出在 `RmlUi/build/native/`。桌面插件分发包包含对应平台的 JNI 库，加载器按 JVM 架构从 `META-INF/natives/<平台>/` 解包加载。平台目录为 `win-x86`、`win-x64`、`linux-x64`、`linux-arm`、`linux-arm64`、`macos-x64` 和 `macos-arm64`。`rw.rmlui.library` 可指定显式绝对路径。Android 由插件 APK 携带 ABI 库，并通过平台库搜索路径加载。

CMake 源码版本及 FreeType 依赖固定在 `Native/CMakeLists.txt`，本地源码与工具路径参数见构建指南。原生库编译、JNI smoke 和完整游戏画面验收分别对应不同验证范围。
