package kim.der.relaycn.rwgdx.classic

import kim.der.relaycn.rwframework.plugin.*
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.ui.DefaultGameUi

/** 独立插件贡献经典界面，不直接访问平台宿主或原版引擎。 */
class ClassicUiPlugin : GamePlugin {
    override val descriptor = PluginDescriptor("rustedwarfare.classic-ui", "1.0", requires = setOf("framework.ui"))
    override fun load(context: PluginContext) {
        val assets = context.services.require(UiAssets::class.java)
        context.registerUi(object : GameUiFactory {
            override val id = "classic"
            override fun create() = DefaultGameUi(ClassicUiTheme(assets))
        })
    }
}
