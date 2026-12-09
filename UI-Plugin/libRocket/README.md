# 原版 libRocket 插件

[插件总览](../README.md) · [桌面宿主](../../Desktop/README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![原版 libRocket 文档经插件界面接入桌面宿主](../../docs/images/architecture.svg)

`uiId=librocket` 使用原版 `com.LibRocket` JNI、原文档、原字体和原生更新/渲染生命周期，通过 libGDX 提交三角形、纹理和输入。构建指定 `-PoriginalDir=<原版目录>`，引擎和 Core 仅作 compileOnly。

桌面发行 JAR 包含 Windows x86/x64 和 Linux x64 的 `rocketConnector`、libRocket 及 FreeType，宿主按当前 JVM 架构解包并加载。Windows x64 FreeType 静态链接 C 运行库。Android 尚无原版 JNI 库，本模块仅发行桌面插件。

主菜单、单人地图列表和设置页使用 Framework `OriginalGameScripts`，通过强类型 `GameCommand` 提交地图启动与设置。业务脚本不执行原版 `ScriptEngine.update`；未知调用明确抛错。RML/RCSS 释放时保留原始字节，动态属性、标题阴影副本和中文字体类在 DOM 载入后处理。纹理支持原版 `nocolor:`、`alpha(...)`、`lazy:` 和 `thumbnail:` 文件前缀；图片当前同步加载。

完整多人、模组、存档管理、`unit:` 实时单位预览、原版缩放与页面最小尺寸及真实 GPU smoke test 尚未完成，不能视为与原版显示完全一致。

## 构建与安装

按构建指南准备原版 `game-lib.jar`、CMake 和 C 工具链，再从仓库根目录运行。Windows 需 x64 MSVC 开发环境和 Ninja。运行时使用游戏安装目录中的原版文档、翻译与字体。

```shell
gradle :UI-Plugin:libRocket:build :UI-Plugin:libRocket:bundleDesktop -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

产物为 `UI-Plugin/libRocket/build/libs/libRocket.jar`。插件直接读取游戏安装目录的 `assets/gui/`、`assets/translations/`、`res/drawable/` 和 `font/`，与引擎共用同一份原版资源。

通过桌面启动页导入 JAR，或放入游戏 JAR 同级 `plugins/`，以 `-Drw.ui=librocket` 选择。入口为 `LibRocketPlugin`，界面实现在 `src/main/kotlin/kim/der/relaycn/rwgdx/librocket/LibRocketGameUi.kt`。本模块的打包规则仅注册桌面发行任务。
