package kim.der.relaycn.rwgdx.plugin

import kim.der.relaycn.rwframework.plugin.*
import kim.der.relaycn.rwframework.ui.GameUiFactory
import java.util.ServiceLoader

/** 保持旧 GameUiFactory 插件的入口兼容，所有实例统一由插件生命周期管理。 */
class BuiltinUiPlugin(private val loader: ClassLoader) : GamePlugin {
    override val descriptor = PluginDescriptor("framework.ui", "1.0")
    override fun load(context: PluginContext) {
        ServiceLoader.load(GameUiFactory::class.java, loader).forEach { context.registerUi(it) }
    }
}
