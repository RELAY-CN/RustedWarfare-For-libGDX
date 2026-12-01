package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import android.view.KeyEvent
import com.corrodinggames.rts.zx.gameFramework.k
import kim.der.relaycn.rwframework.ui.*

class AndroidGameApplication(
    private val activity: RwGdxActivity,
    private val rendererFactory: () -> AndroidEngineRenderer,
    private val uiFactory: () -> GameUi,
    private val clientFactory: (k, RwGdxActivity, AndroidGameView, UiHost) -> AndroidGameClient
) : ApplicationAdapter(), UiHost {
    private lateinit var engine: k
    private lateinit var renderer: AndroidEngineRenderer
    private lateinit var ui: GameUiController
    private lateinit var client: AndroidGameClient
    private val gameView = AndroidGameView({ resize(width, height) }, { renderer.renderer.c() })
    private var suspended = false
    private val enginePointers = mutableSetOf<Int>()
    private val engineKeys = mutableSetOf<Int>()
    override val width get() = Gdx.graphics.width
    override val height get() = Gdx.graphics.height
    override val density get() = Gdx.graphics.density

    override fun create() {
        renderer = rendererFactory()
        // k.A() 的 aT 门禁阻止原版 ak 线程；唯一帧驱动来自 libGDX。
        k.aT = true
        k.be = renderer.renderer
        engine = k.c(activity)
        // 三参数重载负责绑定活动画布；两参数重载是停止宿主的入口。
        engine.a(activity, gameView, true)
        client = clientFactory(engine, activity, gameView, this)
        ui = GameUiController(client, this)
        ui.replace(uiFactory())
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

    override fun resize(width: Int, height: Int) {
        if (!::engine.isInitialized || width <= 0 || height <= 0) return
        renderer.resize(width,height)
        engine.a(width,height)
        if (::ui.isInitialized) ui.resize(width,height)
    }
    override fun render() {
        if (suspended) return
        val delta = Gdx.graphics.deltaTime.coerceIn(0f,0.25f)
        renderer.beginFrame()
        try {
            // 单机暂停停止模拟；联网菜单仍需推进协议和服务器同步。
            if (client.snapshot().phase != GamePhase.PAUSED || engine.bU.C)
                engine.a(delta * 60f,(delta * 1000f).toInt())
        } finally { renderer.endFrame() }
        client.refresh()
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
        if (!::engine.isInitialized) return
        renderer.resume(); gameView.onParentResume(); ui.resume(); suspended = false
    }
    fun replaceUi(next: GameUi) = post(Runnable { releaseInput(); ui.replace(next) })
    override fun post(action: Runnable) = Gdx.app.postRunnable(action)
    override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) {
        Gdx.input.getTextInput(object : Input.TextInputListener {
            override fun input(text: String) = post(Runnable { completed(text) })
            override fun canceled() = post(Runnable { completed(null) })
        },title,initialText,"")
    }
    override fun requestExit() { activity.runOnUiThread { activity.finish() } }
    override fun dispose() {
        Gdx.input.inputProcessor = null
        releaseInput()
        gameView.onParentStop()
        try { if (::ui.isInitialized) ui.close() } finally {
            try { if (::client.isInitialized) client.close() }
            finally { if (::renderer.isInitialized) renderer.close() }
        }
    }
}
