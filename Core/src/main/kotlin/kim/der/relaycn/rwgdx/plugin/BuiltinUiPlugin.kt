package kim.der.relaycn.rwgdx.plugin

import kim.der.relaycn.rwframework.plugin.*
import kim.der.relaycn.rwgdx.ui.DefaultGameUiFactory

/** 标准 Scene2D 展示层按选择加载，不枚举或实例化其他 UI 工厂。 */
class BuiltinUiPlugin : BaseGamePlugin() {
    override val descriptor = PluginDescriptor("framework.ui", "1.0")
    override fun load(context: PluginContext) {
        context.registerUi(DefaultGameUiFactory())
    }
}
