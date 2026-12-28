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
    /** 供宿主识别 Material 插件的唯一标识和版本。 */
    override val descriptor = PluginDescriptor("rustedwarfare.material-ui", "1.0")
    /** 注册 `material` 工厂，优先使用加载时发现的主题服务，未提供时采用内置主题。 */
    override fun load(context: PluginContext) {
        val theme = context.services.find(GameUiTheme::class.java) ?: MaterialUiTheme
        context.registerUi(object : GameUiFactory {
            override val id = "material"
            override fun create() = DefaultGameUi(theme, GameUiLayout.MATERIAL)
        })
        context.registerUi(object : GameUiFactory {
            override val id = "ai-agent"
            override fun create() = AgentUi(DefaultGameUi(theme, GameUiLayout.MATERIAL))
        })
    }
}
