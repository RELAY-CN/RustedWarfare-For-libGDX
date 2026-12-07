package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.ui.GameUiFactory

class OriginalRmlUiPlugin : BaseGamePlugin() {
    override val descriptor = PluginDescriptor("rustedwarfare.original-rmlui", "1.0")
    override fun load(context: PluginContext) = context.registerUi(object : GameUiFactory {
        override val id = "rmlui"
        override fun create() = OriginalRmlGameUi()
    })
}
