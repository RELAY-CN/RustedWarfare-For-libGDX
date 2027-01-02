package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.ui.GameUi
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.plugin.UiAssets

/** 为原版 RML 页面提供基于 RmlUi 的界面插件入口。 */
class OriginalRmlUiPlugin : BaseGamePlugin() {
    /** 供宿主识别原版 RML 界面插件的唯一标识和版本。 */
    override val descriptor = PluginDescriptor("rustedwarfare.original-rmlui", "1.0")
    /** 注册 `rmlui` 工厂，选用该界面时再创建页面实例。 */
    override fun load(context: PluginContext) = context.registerUi(object : GameUiFactory {
        override val id = "rmlui"
        override fun create(): GameUi = if (Gdx.app.type == Application.ApplicationType.Android) {
            AndroidRmlGameUi(context.services.require(UiAssets::class.java))
        } else OriginalRmlGameUi()
    })
}
