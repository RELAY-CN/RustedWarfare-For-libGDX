package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.ui.GameClient
import kim.der.relaycn.rwframework.ui.GameEvent
import kim.der.relaycn.rwframework.ui.GameSnapshot
import kim.der.relaycn.rwframework.ui.GameUi
import kim.der.relaycn.rwframework.ui.UiHost
import kim.der.relaycn.rwframework.ui.UiInput
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.rmlui.RmlRenderer

/**
 * 在 Android 渲染线程上托管触控菜单及 JNI 生命周期。页面状态随界面实例保留，GPU 资源随 Surface 重建。
 *
 * @param assets 当前游戏提供的原版图片
 * @param libRocket 使用 libRocket 1.3 的样式和 JNI 实现
 */
class AndroidRmlGameUi(private val assets: UiAssets, private val libRocket: Boolean = false) : GameUi {
    private lateinit var host: UiHost
    private lateinit var menu: AndroidMenu
    private var renderer: RmlRenderer? = null
    private var paused = false

    override val showsGameBackground = true

    /** 选中后才加载对应 APK 的原生库，翻译和字体由当前游戏提供。 */
    override fun attach(client: GameClient, host: UiHost) {
        check(!::menu.isInitialized)
        System.loadLibrary(if (libRocket) "rw_librocket" else "rw_rmlui")
        this.host = host
        menu = AndroidMenu(client, host, originalTranslations(desktop = false), libRocket)
        createContext()
    }

    private fun createContext() {
        val target = RmlRenderer({ path ->
            menu.readResource(path, assets) { Gdx.files.internal(it).readBytes() }
        }, menu::enqueue)
        renderer = target
        target.createContext(host.width, host.height, host.density)
        menu.bind(target.handle)
    }

    override fun onSnapshot(snapshot: GameSnapshot) = menu.snapshot(snapshot)

    override fun onEvent(event: GameEvent) {
        if (event is GameEvent.Error) {
            Gdx.app.error("AndroidRmlGameUi", event.message)
        }
        menu.event(event)
    }

    override fun resize(width: Int, height: Int) {
        val target = renderer ?: return
        if (width <= 0 || height <= 0) return
        target.resize(width, height)
        menu.resize(width, height, host.density)
    }

    override fun input(event: UiInput) = !paused && renderer != null && menu.input(event)

    override fun render(deltaSeconds: Float) {
        val target = renderer ?: return
        if (paused || menu.playing) return
        menu.update()
        target.draw()
    }

    override fun pause() {
        paused = true
    }

    override fun resume() {
        if (!paused) return
        renderer?.close()
        createContext()
        paused = false
    }

    override fun close() {
        if (::menu.isInitialized) menu.close()
        renderer?.close()
        renderer = null
    }
}
