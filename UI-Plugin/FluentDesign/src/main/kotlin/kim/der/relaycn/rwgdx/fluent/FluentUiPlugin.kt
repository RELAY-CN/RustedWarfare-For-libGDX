package kim.der.relaycn.rwgdx.fluent

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.ui.DefaultGameUi
import kim.der.relaycn.rwgdx.ui.GameUiLayout

/** 独立注册 Fluent 界面，仅使用 Framework 页面服务和 Core renderer。 */
class FluentUiPlugin : BaseGamePlugin() {
    /** 供宿主识别 Fluent 插件的唯一标识和版本。 */
    override val descriptor = PluginDescriptor("rustedwarfare.fluent-ui", "1.0")
    /** 注册 `fluent` 工厂，每次创建界面时使用 Fluent 主题和布局。 */
    override fun load(context: PluginContext) {
        context.registerUi(object : GameUiFactory {
            override val id = "fluent"
            override fun create() = DefaultGameUi(FluentUiTheme, GameUiLayout.FLUENT)
        })
    }
}
