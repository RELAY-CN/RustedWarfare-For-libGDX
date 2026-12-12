package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import android.view.KeyEvent
import android.os.Build
import com.corrodinggames.rts.gameFramework.k
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.plugin.GdxPlugins
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.plugin.HostResources
import kim.der.relaycn.rwgdx.ui.DesignedGameUiTheme
import kim.der.relaycn.rwgdx.ui.GameUiTheme

class AndroidGameApplication(
    private val activity: RwGdxActivity,
    private val rendererFactory: () -> AndroidEngineRenderer,
    private val uiId: String,
    private val protocolId: String?,
    private val clientFactory: (k, RwGdxActivity, AndroidGameView, UiHost) -> AndroidGameClient
) : ApplicationAdapter(), UiHost {
    private lateinit var engine: k
    private lateinit var renderer: AndroidEngineRenderer
    private lateinit var ui: GameUiController
    private lateinit var client: AndroidGameClient
    private lateinit var runtime: AndroidEngineRuntime
    private lateinit var plugins: GdxPlugins
    private val gameView = AndroidGameView({ resize(width, height) }, { renderer.renderer.c() })
    private var suspended = false
    private var disposed = false
    private val enginePointers = mutableSetOf<Int>()
    private val engineKeys = mutableSetOf<Int>()
    override val width get() = Gdx.graphics.width
    override val height get() = Gdx.graphics.height
    override val density get() = Gdx.graphics.density

    override fun create() {
        try { initializeHost() } catch (failure: Throwable) {
            try { dispose() } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    private fun initializeHost() {
        // AndroidApplication 需要已初始化的后端处理 finish，即使插件在开局前失效。
        val loader = try {
            AndroidPluginLoader(activity, uiId, protocolId).loader
        } catch (failure: Exception) {
            dispose()
            activity.showPluginError(failure)
            return
        }
        runtime = AndroidEngineRuntime.acquire(activity, rendererFactory)
        renderer = runtime.renderer
        engine = runtime.engine
        Gdx.app.log("RustedWarfare", "libGDX audio active: ${Gdx.audio.javaClass.name}")
        // 原版地图提示使用引擎 Context 创建窗口，必须绑定当前 Activity。
        k.c(activity)
        // 三参数重载负责绑定活动画布；两参数重载是停止宿主的入口。
        engine.a(activity, gameView, true)
        client = clientFactory(engine, activity, gameView, this)
        plugins = GdxPlugins(client, this, object : UiAssets {
            override fun image(name: String): ByteArray {
                require(name.matches(Regex("[a-z0-9_]+")))
                val id = activity.resources.getIdentifier(name, "drawable", activity.packageName)
                check(id != 0) { "Missing original image: $name" }
                return activity.resources.openRawResource(id).use { it.readBytes() }
            }
        }, loader, uiId, protocolId,
            extraServices = materialTheme(), storage = AndroidPluginStorage(activity))
        ui = GameUiController(plugins.client, this)
        ui.replace(plugins.createUi(uiId))
        Gdx.input.setCatchKey(Input.Keys.BACK, true)
        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun keyDown(keycode: Int): Boolean {
                if (ui.input(UiInput.KeyDown(keycode))) return true
                engineKeys.add(keycode)
                return engine.a(keycode, KeyEvent(KeyEvent.ACTION_DOWN, keycode))
            }
            override fun keyUp(keycode: Int): Boolean {
                // 按下时归引擎的键必须释放，即使松开时 UI 已切换。
                if (engineKeys.remove(keycode)) {
                    engine.b(keycode, KeyEvent(KeyEvent.ACTION_UP, keycode))
                    return true
                }
                return ui.input(UiInput.KeyUp(keycode))
            }
            override fun keyTyped(character: Char) = ui.input(UiInput.Character(character))
            override fun touchDown(x: Int, y: Int, pointer: Int, button: Int): Boolean {
                if (!ui.input(UiInput.PointerDown(x,y,pointer,button))) {
                    enginePointers.add(pointer)
                    gameView.pointer(pointer,x.toFloat(),y.toFloat(),true)
                }
                return true
            }
            override fun touchDragged(x: Int, y: Int, pointer: Int): Boolean {
                if (pointer in enginePointers) gameView.pointer(pointer,x.toFloat(),y.toFloat(),true)
                else ui.input(UiInput.PointerDrag(x,y,pointer))
                return true
            }
            override fun touchUp(x: Int, y: Int, pointer: Int, button: Int): Boolean {
                if (enginePointers.remove(pointer)) gameView.pointer(pointer,x.toFloat(),y.toFloat(),false)
                else ui.input(UiInput.PointerUp(x,y,pointer,button))
                return true
            }
            override fun touchCancelled(x: Int, y: Int, pointer: Int, button: Int) = touchUp(x, y, pointer, button)
        }
        resize(width,height)
    }

    private fun materialTheme(): Map<Class<*>, Any> {
        if (uiId != "material" || Build.VERSION.SDK_INT < 31) return emptyMap()
        // 每次启动读取当前壁纸色，Android ARGB 转为主题使用的 RGB 十六进制。
        fun color(id: Int) = (activity.getColor(id) and 0xffffff).toString(16).padStart(6, '0')
        val theme = object : DesignedGameUiTheme(
            canvas = color(android.R.color.system_neutral1_900),
            surface = color(android.R.color.system_neutral1_800),
            accent = color(android.R.color.system_accent1_200),
            onAccent = color(android.R.color.system_accent1_800),
            text = color(android.R.color.system_neutral1_100),
            radius = 14,
        ) {}
        return mapOf(GameUiTheme::class.java to theme)
    }

    override fun resize(width: Int, height: Int) {
        if (!::engine.isInitialized || width <= 0 || height <= 0) return
        renderer.resize(width,height)
        engine.a(width,height)
        if (::ui.isInitialized) ui.resize(width,height)
    }
    override fun render() {
        if (suspended || disposed) return
        val delta = Gdx.graphics.deltaTime.coerceIn(0f,0.25f)
        plugins.beforeFrame(delta)
        renderer.beginFrame()
        try {
            // 单机暂停停止模拟；联网菜单仍需推进协议和服务器同步。
            if (plugins.client.snapshot().phase != GamePhase.PAUSED || engine.bU.C)
                engine.a(delta * 60f,(delta * 1000f).toInt())
        } finally { renderer.endFrame() }
        client.refresh()
        plugins.afterFrame(delta)
        if (plugins.client.snapshot().phase != GamePhase.PLAYING) releaseInput()
        ui.render(delta)
    }
    private fun releaseInput() {
        if (::engine.isInitialized) engineKeys.forEach { engine.b(it, KeyEvent(KeyEvent.ACTION_UP, it)) }
        engineKeys.clear(); enginePointers.clear(); gameView.clearTouches()
    }
    override fun pause() {
        suspended = true; releaseInput(); gameView.onParentPause()
        if (::ui.isInitialized) ui.pause()
    }
    override fun resume() {
        if (!::engine.isInitialized || disposed || !suspended) return
        renderer.resume(); gameView.onParentResume(); ui.resume(); suspended = false
    }
    fun replaceUi(next: GameUi) = post(Runnable { releaseInput(); ui.replace(next) })
    override fun post(action: Runnable) = activity.postRunnable(action)
    override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) {
        Gdx.input.getTextInput(object : Input.TextInputListener {
            override fun input(text: String) = post(Runnable { completed(text) })
            override fun canceled() = post(Runnable { completed(null) })
        },title,initialText,"")
    }
    override fun requestExit() { activity.runOnUiThread { activity.finish() } }
    override fun dispose() {
        if (disposed) return
        disposed = true
        HostResources.close(
            { Gdx.input.inputProcessor = null },
            { releaseInput(); gameView.onParentStop() },
            { if (::ui.isInitialized) ui.close() },
            { if (::plugins.isInitialized) plugins.close() },
            { if (::client.isInitialized) client.close() },
            { if (::engine.isInitialized) {
                engine.am = null
                engine.an = null
                engine.ao = null
                if (engine.al === activity) k.c(activity.applicationContext)
            } },
            { if (::runtime.isInitialized) runtime.detach() }
        )
    }
}
