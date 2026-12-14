package kim.der.relaycn.rwgdx.librocket

import kim.der.relaycn.rwframework.plugin.BaseGamePlugin
import kim.der.relaycn.rwframework.plugin.PluginContext
import kim.der.relaycn.rwframework.plugin.PluginDescriptor
import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import kim.der.relaycn.rwframework.ui.GameUiFactory

/** 选择插件时才创建原版 JNI 上下文，避免影响其他 UI 的启动。 */
class LibRocketPlugin : BaseGamePlugin() {
    /** 供宿主识别原版 libRocket 插件的唯一标识和版本。 */
    override val descriptor = PluginDescriptor("rustedwarfare.librocket", "1.0")
    /** 注册 `librocket` 工厂，在创建界面时才构造原版 JNI 适配器。 */
    override fun load(context: PluginContext) = context.registerUi(object : GameUiFactory {
        override val id = "librocket"
        override fun create() = LibRocketGameUi()
    })

    /** 提供与插件声明一致的原生平台兼容性检查。 */
    companion object {
        /** 直接构造 UI 时也读取同一份声明，避免绕过宿主预检后初始化不兼容 JNI。 */
        internal fun requireSupportedPlatform() {
            val resource = "${PluginDeclaration.RESOURCE_PREFIX}${LibRocketPlugin::class.java.name}.properties"
            val declaration = checkNotNull(LibRocketPlugin::class.java.classLoader.getResourceAsStream(resource)) {
                "Missing libRocket platform declaration"
            }.use(PluginDeclaration::read)
            check(declaration.supportsPlatform()) {
                "libRocket does not support ${PluginDeclaration.currentPlatform()}; supported: ${declaration.supportedPlatforms.joinToString()}"
            }
        }
    }
}
