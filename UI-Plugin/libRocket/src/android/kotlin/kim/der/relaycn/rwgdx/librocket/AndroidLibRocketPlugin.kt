package kim.der.relaycn.rwgdx.librocket

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.originalrml.AndroidRmlGameUi
import kim.der.relaycn.rwgdx.plugin.UiAssets

/** 独立移动 APK 入口，使用随包构建的 libRocket Core 和 Controls。 */
class AndroidLibRocketPlugin : BaseGamePlugin() {
    override val descriptor = PluginDescriptor("rustedwarfare.librocket", "1.0")

    override fun load(context: PluginContext) = context.registerUi(object : GameUiFactory {
        override val id = "librocket"
        override fun create() = AndroidRmlGameUi(context.services.require(UiAssets::class.java), libRocket = true)
    })
}
