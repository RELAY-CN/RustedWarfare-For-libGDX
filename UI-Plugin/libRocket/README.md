# 原版 libRocket 插件

[插件总览](../README.md) · [桌面宿主](../../Desktop/README.md) · [构建环境](../../docs/build.md#环境与框架依赖)

![原版 libRocket 文档经插件界面接入桌面宿主](../../docs/images/architecture.svg)

`uiId=librocket` 使用原版 `com.LibRocket` JNI、原文档、原字体和原生更新/渲染生命周期，通过 libGDX 提交三角形、纹理和输入。构建指定 `-PoriginalDir=<原版目录>`，引擎和 Core 仅作 compileOnly。

桌面运行须由宿主提供与架构匹配的 `rocketConnector`、libRocket 和 FreeType 原生库，并在 JVM 启动时配置 `java.library.path`。Android 尚无原版 JNI 库，不支持运行，也不应发布 APK。

主菜单、单人地图列表和设置页使用 Framework `OriginalGameScripts`，通过强类型 `GameCommand` 提交地图启动与设置。业务脚本不执行原版 `ScriptEngine.update`；未知调用明确抛错。RML/RCSS 释放时保留原始字节，动态属性、标题阴影副本和中文字体类在 DOM 载入后处理。纹理支持原版 `nocolor:`、`alpha(...)`、`lazy:` 和 `thumbnail:` 文件前缀；图片当前同步加载。

完整多人、模组、存档管理、`unit:` 实时单位预览、原版缩放与页面最小尺寸及真实 GPU smoke test 尚未完成，不能视为与原版显示完全一致。

## 构建与安装

按构建指南发布本地依赖，准备包含 `game-lib.jar`、`assets/gui/mainMenu.rml`、翻译和完整字体的原版目录，再从仓库根目录运行。

```shell
gradle :UI-Plugin:libRocket:build :UI-Plugin:libRocket:bundleDesktop -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

产物为 `UI-Plugin/libRocket/build/libs/libRocket.jar`。构建将选定的原版 UI 资源写入 `original-ui/` 并生成索引，字体打包模式当前为 `font/*.ttf`，宿主还需提供运行所用的原版字体资源。

通过桌面启动页导入 JAR，或放入游戏 JAR 同级 `plugins/`，以 `-Drw.ui=librocket` 选择。入口为 `LibRocketPlugin`，界面实现在 `src/main/kotlin/kim/der/relaycn/rwgdx/librocket/LibRocketGameUi.kt`。本模块的打包规则仅注册桌面发行任务。
