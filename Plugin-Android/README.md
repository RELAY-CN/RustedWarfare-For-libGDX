# Android 插件配置页

`Plugin-Android` 为 RmlUi、libRocket、Material、HIG 和 Fluent 五个插件 APK 提供配置页。游戏启动页通过 Android 的 Activity 结果接收界面选择和插件设置。

[游戏启动页](../Android/README.md) · [界面插件](../UI-Plugin/README.md) · [Android 构建环境](../docs/build.md#android)

![Android 9 上使用内置配色的 Material 主菜单](../docs/images/android-material-menu.png)

## 应用已安装的界面

1. 在 Android 上安装插件 APK。打开游戏启动页，点「配置已安装插件」，选择插件应用。
2. 在插件配置页点「应用到游戏」。回到启动页后，核对「界面」和「联机协议」，点「启动游戏」。

在 Android 12 及以上版本，Material 提供「使用系统壁纸动态色」开关。开启后，游戏每次启动都会读取当前系统配色。关闭后使用上图所示的内置配色。

从桌面图标单独打开 Material 插件时，「保存」只记录插件自己的偏好。要把选择交给游戏，请从游戏启动页再次打开配置页并点「应用到游戏」。

通过「导入插件 APK」添加的文件保存在游戏私有目录。如果已导入同一插件，先在「管理已导入插件」中移除该副本，再启用已安装的应用，以免插件声明重复。

## 配置如何传递

[UiPluginPackaging](../buildSrc/src/main/kotlin/UiPluginPackaging.kt) 把共用 Activity 和主题资源打进各插件 APK，并在清单中声明 `rw.ui` 和 `kim.der.relaycn.rwframework.CONFIGURE_PLUGIN`。游戏通过这个动作查找可用的配置页。

[PluginConfigurationActivity](src/main/java/kim/der/relaycn/rwgdx/pluginconfig/PluginConfigurationActivity.java) 从应用清单读取 `rw.ui`，用 `RESULT_OK` 返回界面标识。支持动态色的 Material 还会返回布尔值 `rw.material.dynamicColor`。

[PluginPickerActivity](../Android/src/main/kotlin/kim/der/relaycn/rwgdx/host/PluginPickerActivity.kt) 核对返回的界面、插件声明和依赖，再保存选择。取消配置时，启动页沿用上次保存的设置。
