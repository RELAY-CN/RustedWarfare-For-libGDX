package kim.der.relaycn.rwgdx.plugin

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.plugin.*
import kim.der.relaycn.rwframework.protocol.GameProtocol
import kim.der.relaycn.rwframework.ui.*

/** 宿主先关闭 UI，再关闭协议与设置订阅，最后卸载插件及平台 ClassLoader。
 *
 * 构造时发现并加载所选插件及依赖，操作应保持在构造线程。类加载器由平台拥有，本类不关闭它。
 *
 * @param base 原版业务客户端
 * @param host 平台 UI 宿主
 * @param assets UI 资源服务
 * @param loader 插件发现和加载使用的类加载器
 * @param selectedUi 要装载的 UI ID，必须有唯一插件提供
 * @param selectedProtocol 协议 ID；null 使用 legacy 原版协议
 * @param extraServices 平台额外服务；同类型内置服务优先
 * @param storage 插件存储服务
 */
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
    /**
     * 包含设置贡献的业务客户端；持有插件租约，随本宿主包装关闭。
     */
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
    /**
     * 创建已装载插件提供的 UI。
     *
     * @param id 已登记的 UI ID
     * @return 需在本对象关闭前由宿主关闭的界面实例
     * @throws IllegalStateException ID 未登记或管理器状态不允许创建
     */
    fun createUi(id: String): GameUi = manager.createUi(id)
    /**
     * 向可替换协议转发帧前处理；legacy 模式无操作。
     *
     * @param delta 帧步长，秒
     */
    fun beforeFrame(delta: Float) { protocol?.beforeFrame(delta) }
    /**
     * 向可替换协议转发帧后处理；legacy 模式无操作。
     *
     * @param delta 帧步长，秒
     */
    fun afterFrame(delta: Float) { protocol?.afterFrame(delta) }
    /**
     * 按设置客户端、协议、插件管理器顺序释放资源；宿主须先关闭活跃 UI。
     */
    override fun close() {
        HostResources.close(
            { if (::client.isInitialized) client.close() },
            { val active = protocol; protocol = null; active?.close() },
            { manager.close() }
        )
    }
}
