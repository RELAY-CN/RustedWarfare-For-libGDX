package kim.der.relaycn.rwgdx.material

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.ui.DefaultGameUi
import kim.der.relaycn.rwgdx.ui.GameUiLayout
import kim.der.relaycn.rwgdx.ui.GameUiTheme

/** 独立注册 Material 界面，仅使用 Framework 页面服务和 Core renderer。 */
class MaterialUiPlugin : BaseGamePlugin() {
    override val descriptor = PluginDescriptor("rustedwarfare.material-ui", "1.0")
    override fun load(context: PluginContext) {
        val theme = context.services.find(GameUiTheme::class.java) ?: MaterialUiTheme
        context.registerUi(object : GameUiFactory {
            override val id = "material"
            override fun create() = DefaultGameUi(theme, GameUiLayout.MATERIAL)
        })
    }
}
