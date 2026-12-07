package kim.der.relaycn.rwgdx.plugin

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.plugin.*
import kim.der.relaycn.rwframework.protocol.GameProtocol
import kim.der.relaycn.rwframework.ui.*

/** 宿主先关闭 UI，再关闭协议与设置订阅，最后卸载插件及平台 ClassLoader。 */
class GdxPlugins(
    base: GameClient,
    host: UiHost,
    assets: UiAssets,
    loader: ClassLoader,
    selectedUi: String,
    selectedProtocol: String?,
    extraServices: Map<Class<*>, Any> = emptyMap(),
    storage: PluginStorage = GdxPluginStorage()
) : AutoCloseable {
    private val manager = PluginManager(PluginServices(extraServices +
        (if (base is GameSettings) mapOf(GameSettings::class.java to base) else emptyMap()) + mapOf(
        GameClient::class.java to base, UiHost::class.java to host,
        PluginStorage::class.java to storage, UiAssets::class.java to assets
    )))
    private var protocol: GameProtocol? = null
    lateinit var client: PluginGameClient
        private set

    init {
        try {
            val declarations = PluginDeclaration.discover(loader)
            val uiPlugin = declarations.singleOrNull { selectedUi in it.uiIds }
                ?: error("Install exactly one UI plugin for: $selectedUi")
            val selected = selectedProtocol ?: "legacy"
            val selectedIds = mutableSetOf(uiPlugin.descriptor.id)
            if (selected != "legacy") {
                val protocolPlugin = declarations.singleOrNull { selected in it.protocolIds }
                    ?: error("Install exactly one protocol plugin for: $selected")
                selectedIds.add(protocolPlugin.descriptor.id)
            }
            manager.loadDeclared(declarations, selectedIds, loader)
            if (selected != "legacy") protocol = manager.createProtocol(selected)
            client = manager.decorateClient(protocol ?: base, host)
            Gdx.app.log("Plugins", "Loaded ${manager.plugins().joinToString { "${it.id}@${it.version}" }}; protocol=$selected")
        } catch (failure: Throwable) {
            try { close() } catch (closeFailure: Throwable) { failure.addSuppressed(closeFailure) }
            throw failure
        }
    }
    fun createUi(id: String): GameUi = manager.createUi(id)
    fun beforeFrame(delta: Float) { protocol?.beforeFrame(delta) }
    fun afterFrame(delta: Float) { protocol?.afterFrame(delta) }
    override fun close() {
        HostResources.close(
            { if (::client.isInitialized) client.close() },
            { val active = protocol; protocol = null; active?.close() },
            { manager.close() }
        )
    }
}
