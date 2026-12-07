package kim.der.relaycn.rwgdx.rmlui

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor

/** 仅在用户选择 RmlUi 后注册工厂，原生库仍在 UI 挂载时打开。 */
class RmlUiPlugin : BaseGamePlugin() {
    override val descriptor = PluginDescriptor("rustedwarfare.rmlui", "1.0")
    override fun load(context: PluginContext) = context.registerUi(RmlGameUiFactory())
}
