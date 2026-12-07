package kim.der.relaycn.rwgdx.hig

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.ui.DefaultGameUi
import kim.der.relaycn.rwgdx.ui.GameUiLayout

/** 独立注册 Hig 界面，仅使用 Framework 页面服务和 Core renderer。 */
class HigUiPlugin : BaseGamePlugin() {
    override val descriptor = PluginDescriptor("rustedwarfare.hig-ui", "1.0")
    override fun load(context: PluginContext) {
        context.registerUi(object : GameUiFactory {
            override val id = "hig"
            override fun create() = DefaultGameUi(HigUiTheme, GameUiLayout.HIG)
        })
    }
}
