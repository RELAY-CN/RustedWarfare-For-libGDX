rootProject.name = "RustedWarfare-For-libGDX"
include("Core", "Desktop", "Android", "Java-Doc", "RmlUi", "Plugin-Android")
include(
    "UI-Plugin:libRocket",
    "UI-Plugin:RmlUi-libRocket",
    "UI-Plugin:MaterialDesign",
    "UI-Plugin:HumanInterfaceGuidelines",
    "UI-Plugin:FluentDesign",
)
// 技术探索与主线共享根构建配置，平台模块之间不引入运行时依赖。
include("Desktop-LwJGL3")
