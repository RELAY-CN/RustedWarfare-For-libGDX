package kim.der.relaycn.rwgdx.host

import android.app.AlertDialog
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.utils.ScreenUtils
import android.view.KeyEvent
import android.os.Build
import com.corrodinggames.rts.appFramework.InGameActivity
import com.corrodinggames.rts.gameFramework.AndroidProtocolHost
import com.corrodinggames.rts.gameFramework.e.a as Storage
import com.corrodinggames.rts.gameFramework.k
import kim.der.relaycn.rwframework.capture.FrameCapture
import kim.der.relaycn.rwframework.protocol.GameProtocolHost
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.graphics.GdxFrameCapture
import kim.der.relaycn.rwgdx.plugin.GdxPlugins
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.plugin.HostResources
import kim.der.relaycn.rwgdx.ui.DesignedGameUiTheme
import kim.der.relaycn.rwgdx.ui.GameUiTheme
import java.io.File
import java.util.UUID

/** 把当前 Activity 的输入、界面和帧循环接入进程内复用的安卓引擎。 */
class AndroidGameApplication(
    private val activity: RwGdxActivity,
    private val rendererFactory: () -> AndroidEngineRenderer,
    private val uiId: String,
    private val protocolId: String?,
    private val clientFactory: (k, RwGdxActivity, AndroidGameView, UiHost) -> AndroidGameClient
) : GuardedApplication(), UiHost {
    private lateinit var engine: k
    private lateinit var renderer: AndroidEngineRenderer
    private lateinit var ui: GameUiController
    private lateinit var client: AndroidGameClient
    private lateinit var runtime: AndroidEngineRuntime
    private lateinit var plugins: GdxPlugins
    private lateinit var inGameMenu: InGameMenu
    private var menuDialog: AlertDialog? = null
    @Volatile private var menuFinishRequested = false
    // 原版菜单构造器需要主线程 Looper。窗口和生命周期始终由真正的 RwGdxActivity 管理。
    private val menuAdapter = object : InGameActivity() {
        override fun selectMenuOption(option: Int) = selectMenuOptionInternal(option)
        override fun selectMenuOptionInternal(option: Int) = post(Runnable { handleMenuOption(option) })
        override fun isFinishing() = menuFinishRequested || activity.isFinishing
        override fun finish() {
            if (menuFinishRequested) return
            menuFinishRequested = true
            activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) activity.finish() }
        }
        override fun showPCMainMenu() = Unit
    }
    private val capture = GdxFrameCapture()
    private val gameView = AndroidGameView({ resize(width, height) }, { renderer.renderer.c() })
    private var suspended = false
    @Volatile private var disposed = false
    private val engineKeys = mutableSetOf<Int>()
    /** 当前 libGDX 绘制区域的宽度，供视图和界面布局使用。 */
    override val width get() = Gdx.graphics.width
    /** 当前 libGDX 绘制区域的高度，供视图和界面布局使用。 */
    override val height get() = Gdx.graphics.height
    /** 安卓图形后端提供的显示密度，供界面缩放使用。 */
    override val density get() = Gdx.graphics.density

    /** 先加载插件，再取得运行时并挂接视图和输入。加载器初始化失败时交由 Activity 显示错误。 */
    override fun createGame() {
        // AndroidApplication 需要已初始化的后端处理 finish，即使插件在开局前失效。
        val loader = try {
            AndroidPluginLoader(activity, uiId, protocolId)
        } catch (failure: Exception) {
            dispose()
            activity.showPluginError(failure)
            return
        }
        runtime = AndroidEngineRuntime.acquire(activity, rendererFactory)
        renderer = runtime.renderer
        engine = runtime.engine
        engine.bN.sendReports = false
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
        }, loader.loader, loader.selection, protocolId,
            extraServices = materialTheme() + mapOf(
                FrameCapture::class.java to capture,
                GameProtocolHost::class.java to AndroidProtocolHost(engine, activity, gameView, client),
            ),
            storage = AndroidPluginStorage(activity))
        inGameMenu = InGameMenu(plugins.client, this, { dialog(it) }, ::dialog, ::exportMap)
        gameView.setInGameActivity(menuAdapter)
        ui = GameUiController(plugins.client, this)
        ui.replace(plugins.createUi(uiId))
        Gdx.input.setCatchKey(Input.Keys.BACK, true)
        Gdx.input.inputProcessor = protect(object : InputAdapter() {
            override fun keyDown(keycode: Int): Boolean {
                if (ui.input(UiInput.KeyDown(keycode))) return true
                engineKeys.add(keycode)
                val engineKey = engineKeyCodeForAndroid(keycode)
                return engine.a(engineKey, KeyEvent(KeyEvent.ACTION_DOWN, engineKey))
            }
            override fun keyUp(keycode: Int): Boolean {
                // 按下时归引擎的键必须释放，即使松开时 UI 已切换。
                if (engineKeys.remove(keycode)) {
                    val engineKey = engineKeyCodeForAndroid(keycode)
                    engine.b(engineKey, KeyEvent(KeyEvent.ACTION_UP, engineKey))
                    return true
                }
                return ui.input(UiInput.KeyUp(keycode))
            }
            override fun keyTyped(character: Char) = ui.input(UiInput.Character(character))
            override fun touchDown(x: Int, y: Int, pointer: Int, button: Int): Boolean {
                if (!ui.input(UiInput.PointerDown(x,y,pointer,button))) {
                    gameView.pointer(pointer,x.toFloat(),y.toFloat(),true)
                }
                return true
            }
            override fun touchDragged(x: Int, y: Int, pointer: Int): Boolean {
                if (gameView.hasPointer(pointer)) gameView.pointer(pointer,x.toFloat(),y.toFloat(),true)
                else ui.input(UiInput.PointerDrag(x,y,pointer))
                return true
            }
            override fun touchUp(x: Int, y: Int, pointer: Int, button: Int): Boolean {
                if (gameView.hasPointer(pointer)) gameView.pointer(pointer,x.toFloat(),y.toFloat(),false)
                else ui.input(UiInput.PointerUp(x,y,pointer,button))
                return true
            }
            override fun touchCancelled(x: Int, y: Int, pointer: Int, button: Int): Boolean {
                if (gameView.hasPointer(pointer)) gameView.clearTouches()
                else ui.input(UiInput.PointerUp(-1, -1, pointer, button))
                return true
            }
        })
        resize(width,height)
    }

    private fun handleMenuOption(option: Int) {
        if (inGameMenu.select(option)) return
        when (option) {
            9 -> engine.bl = !engine.bl
            11 -> engine.cb?.h?.b()?.let { dialog(it) }
            22 -> { engine.cR = true; engine.bP.u = false }
            else -> dialog("当前引擎不支持菜单操作 $option")
        }
    }

    private fun dialog(text: String, canReturn: Boolean = false, answer: ((InGameMenu.Decision?) -> Unit)? = null) {
        releaseInput()
        activity.runOnUiThread {
            if (disposed || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            fun complete(choice: InGameMenu.Decision?) {
                if (answer != null) post(Runnable { answer(choice) })
            }
            menuDialog?.dismiss()
            val builder = AlertDialog.Builder(activity).setMessage(text)
                .setPositiveButton(android.R.string.ok) { _, _ -> complete(InGameMenu.Decision.ACCEPT) }
            if (answer != null) builder.setNegativeButton(android.R.string.cancel) { _, _ -> complete(null) }
                .setOnCancelListener { complete(null) }
            if (canReturn) builder.setNeutralButton("返回房间") { _, _ -> complete(InGameMenu.Decision.RETURN_TO_ROOM) }
            menuDialog = builder.show().apply {
                setOnDismissListener { if (menuDialog === this) menuDialog = null }
            }
        }
    }

    private fun exportMap(name: String) {
        require(AndroidGameContent.isSafeName("$name.tmx")) { "无效地图名称" }
        val directory = "/SD/rustedWarfare/maps/"
        val target = File(Storage.e("$directory$name.tmx"))
        require(!Storage.i(target.path)) { "同名地图已存在" }
        val staged = "${directory}pending-${UUID.randomUUID()}.tmx"
        val source = File(Storage.e(staged))
        try {
            check(engine.bI.a(engine.di, staged) && Storage.i(source.path) &&
                Storage.a(source)?.use { it.read() != -1 } == true) { "地图写入失败，请检查存储权限和空间" }
            AndroidGameContent.transferFiles(source, target, false)
        } finally {
            if (Storage.i(source.path)) check(Storage.b(source)) { "无法清理临时地图：$source" }
        }
    }

    private fun materialTheme(): Map<Class<*>, Any> {
        if (uiId != "material" || Build.VERSION.SDK_INT < 31) return emptyMap()
        val preferences = AndroidPluginLoader.preferences(activity)
        if (!preferences.getBoolean(AndroidPluginLoader.MATERIAL_DYNAMIC_COLOR, true)) return emptyMap()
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

    /** 引擎就绪且宽高均为正值时，同步画布、引擎和已挂载的界面。 */
    override fun resizeGame(width: Int, height: Int) {
        if (!::engine.isInitialized || width <= 0 || height <= 0) return
        renderer.resize(width,height)
        engine.a(width,height)
        if (::ui.isInitialized) ui.resize(width,height)
    }
    /** 单帧最多推进 0.25 秒。单机暂停时停止模拟，联网暂停时仍同步房间状态。 */
    override fun renderGame() {
        if (suspended || disposed) return
        val delta = Gdx.graphics.deltaTime.coerceIn(0f,0.25f)
        plugins.beforeFrame(delta)
        renderer.beginFrame()
        try {
            val phase = plugins.client.snapshot().phase
            // 退局后引擎可能不再绘制背景，透明菜单不能沿用上一帧的字形和按钮。
            if (phase != GamePhase.PLAYING) ScreenUtils.clear(0.06f, 0.09f, 0.12f, 1f)
            // 单机暂停停止模拟；联网菜单仍需推进协议和服务器同步。
            if (phase != GamePhase.PAUSED || engine.bU.C && !engine.bU.G) {
                engine.a(delta * 60f,(delta * 1000f).toInt())
            }
        } finally { renderer.endFrame() }
        client.refresh()
        plugins.afterFrame(delta)
        if (plugins.client.snapshot().phase != GamePhase.PLAYING) {
            inGameMenu.invalidate()
            releaseInput()
        }
        ui.render(delta)
        capture.endFrame()
    }
    private fun releaseInput() {
        if (::engine.isInitialized) engineKeys.forEach {
            val engineKey = engineKeyCodeForAndroid(it)
            engine.b(engineKey, KeyEvent(KeyEvent.ACTION_UP, engineKey))
        }
        engineKeys.clear(); gameView.clearTouches()
    }
    /** 挂起帧循环，释放引擎按键和触点，并通知视图和界面暂停。 */
    override fun pauseGame() {
        capture.pause()
        suspended = true; releaseInput(); gameView.onParentPause()
        if (::ui.isInitialized) ui.pause()
    }
    /** 仅在宿主已挂起且引擎仍有效时恢复渲染器、视图和界面。 */
    override fun resumeGame() {
        if (!::engine.isInitialized || disposed || !suspended) return
        renderer.resume()
        gameView.onParentResume()
        capture.resume()
        ui.resume()
        suspended = false
    }
    /** 将界面替换排入渲染队列，切换前释放旧界面期间按下的键和触点。 */
    fun replaceUi(next: GameUi) = post(Runnable { releaseInput(); ui.replace(next) })
    /** 把任务排入当前 Activity 对应的 libGDX 渲染队列。 */
    override fun post(action: Runnable) = activity.postRunnable { guarded(action) }
    /** 显示系统文本输入框，通过渲染队列交付结果，取消时传入 `null`。 */
    override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) {
        Gdx.input.getTextInput(object : Input.TextInputListener {
            override fun input(text: String) = post(Runnable { completed(text) })
            override fun canceled() = post(Runnable { completed(null) })
        }, title, initialText, "", if (PasswordInput.isPassword(title)) Input.OnscreenKeyboardType.Password
            else Input.OnscreenKeyboardType.Default)
    }
    /** 在安卓主线程请求结束当前 Activity。 */
    override fun requestExit() { activity.runOnUiThread { activity.finish() } }
    /** 释放输入、界面、插件和客户端，解除 Activity 与运行时的关联，保留进程内的引擎。 */
    override fun disposeGame() {
        if (disposed) return
        disposed = true
        gameView.setInGameActivity(null)
        activity.runOnUiThread { menuDialog?.dismiss(); menuDialog = null }
        capture.close()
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

/** 原始 Back 键只在进入引擎时改为 Escape，宿主仍按原键码跟踪成对释放。 */
@JvmName("engineKeyCodeForAndroid")
internal fun engineKeyCodeForAndroid(keycode: Int) =
    if (keycode == Input.Keys.BACK) KeyEvent.KEYCODE_ESCAPE else keycode
