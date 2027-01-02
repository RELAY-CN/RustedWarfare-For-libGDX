package kim.der.relaycn.rwgdx.host

import android.content.ServerContext
import android.graphics.Point
import android.os.Looper
import com.badlogic.gdx.Application
import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.InputProcessor
import com.corrodinggames.rts.appFramework.g
import com.corrodinggames.rts.gameFramework.ac as InputController
import com.corrodinggames.rts.gameFramework.DesktopProtocolHost
import com.corrodinggames.rts.gameFramework.e.a as Storage
import com.corrodinggames.rts.gameFramework.l
import com.corrodinggames.rts.gameFramework.n
import com.corrodinggames.librocket.scripts.ScriptEngine
import kim.der.relaycn.rwframework.capture.FrameCapture
import kim.der.relaycn.rwframework.protocol.GameProtocolHost
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.audio.DesktopSoundFactory
import kim.der.relaycn.rwgdx.audio.DesktopMusicFactory
import kim.der.relaycn.rwgdx.graphics.DesktopGameRenderer
import kim.der.relaycn.rwgdx.graphics.GameFonts
import kim.der.relaycn.rwgdx.graphics.GdxFrameCapture
import kim.der.relaycn.rwgdx.plugin.GdxPlugins
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.plugin.HostResources
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CompletableFuture

/** 在桌面窗口内驱动原版引擎，管理渲染、音频、插件和游戏输入的生命周期。 */
class DesktopGameApplication(
    private val owner: GuardedApplication? = null,
    private var onLoading: ((String) -> Unit)? = null
) : ApplicationAdapter(), UiHost {
    private lateinit var application: Application
    private lateinit var engine: l
    private lateinit var view: DesktopGameView
    private lateinit var client: DesktopGameClient
    private lateinit var ui: GameUiController
    private lateinit var renderer: DesktopGameRenderer
    private lateinit var sounds: DesktopSoundFactory
    private lateinit var music: DesktopMusicFactory
    private lateinit var pluginLoader: DesktopPluginLoader
    private lateinit var plugins: GdxPlugins
    private lateinit var inGameMenu: InGameMenu
    private val capture = GdxFrameCapture()
    private var fullMap = false
    private val videoBuffers by lazy { com.corrodinggames.rts.game.b.c() }

    private lateinit var gameInput: InputProcessor
    private var textInput: DesktopTextInput? = null
    @Volatile private var disposed = false
    private val gameKeys = mutableSetOf<Int>()
    private val gameButtons = mutableSetOf<Int>()
    private var pointerX = 0f
    private var pointerY = 0f
    /** 当前窗口的 libGDX 布局宽度。 */
    override val width get() = Gdx.graphics.width
    /** 当前窗口的 libGDX 布局高度。 */
    override val height get() = Gdx.graphics.height
    // 远程会话可能没有物理显示器，此时 LWJGL 无法读取 PPI，按窗口像素比布局。
    /** 桌面界面计算布局缩放时使用的显示密度。 */
    override val density get() = if (org.lwjgl.glfw.GLFW.glfwGetPrimaryMonitor() == 0L)
        Gdx.graphics.backBufferWidth.toFloat() / width.coerceAtLeast(1) else Gdx.graphics.density
    /** 把任务投递给创建此宿主的应用，排队前和执行前均检查宿主是否已释放。 */
    override fun post(action: Runnable) {
        // Gdx.app 可指向后续宿主，旧连接与输入回调必须留在发起它们的应用。
        if (!disposed) application.postRunnable {
            if (!disposed) owner?.guarded(action) ?: action.run()
        }
    }
    /** 请求创建此宿主的桌面应用退出。 */
    override fun requestExit() = application.exit()
    /** 通过当前应用显示文本输入框，结果投回原应用的渲染队列，取消时传入 `null`。 */
    override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) {
        dialog(title, initialText) { decision, text ->
            completed(text.takeIf { decision == InGameMenu.Decision.ACCEPT })
        }
    }

    private fun message(text: String) = dialog(text)

    private fun dialog(title: String, initial: String? = null, canReturn: Boolean = false,
                       completed: ((InGameMenu.Decision?, String?) -> Unit)? = null) {
        if (disposed) return
        if (textInput != null) return post(Runnable { completed?.invoke(null, null) })
        releaseGameInput()
        val dialog = DesktopTextInput(title, initial, plugins.client.snapshot().phase, completed != null, canReturn) { source, answer ->
            // 退出派发栈后再释放舞台。重复按键或已失效的结果不能关闭下一个输入框。
            post(Runnable {
                if (textInput === source) {
                    val text = source.text
                    closeTextInput()
                    completed?.invoke(answer.takeIf { source.phase == plugins.client.snapshot().phase }, text)
                }
            })
        }
        textInput = dialog
        application.input.inputProcessor = owner?.protect(dialog) ?: dialog
    }

    private fun closeTextInput() {
        val dialog = textInput ?: return
        textInput = null
        if (!disposed) application.input.inputProcessor = gameInput
        dialog.dispose()
    }

    /** 绑定当前桌面应用并初始化引擎与插件。初始化失败会先清理已取得的资源，再抛出原异常。 */
    override fun create() {
        application = Gdx.app
        try { initializeHost() } catch (failure: Throwable) {
            try { dispose() } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    private fun initializeHost() {
        // 与 Main.g 的 Looper 等价，但不启动原窗口或脚本 UI。
        val ready = CompletableFuture<Unit>()
        Thread({
            try { l.aq(); Looper.a(); ready.complete(Unit); Looper.c() }
            catch (failure: Throwable) { ready.completeExceptionally(failure); throw failure }
        }, "rw-android-looper").apply { isDaemon = true; start() }
        ready.join()
        l.aU = true; l.bb = true; l.aX = true; l.aW = true; l.aY = true
        renderer = DesktopGameRenderer()
        renderer.configureFont(GameFonts.resolve())
        l.bh = renderer
        sounds = DesktopSoundFactory()
        music = DesktopMusicFactory()
        com.corrodinggames.rts.gameFramework.a.e.c = sounds
        com.corrodinggames.rts.gameFramework.am.a = music
        // 原版 Main 同样在引擎创建前切换 HTTP 实现，否则私有房自检也会调用 Android 的空实现。
        com.corrodinggames.rts.gameFramework.j.n.d = com.corrodinggames.rts.java.k()
        InputController.b = DesktopKeyboard
        l.ck = Point(width, height)
        engine = l.a(ServerContext(), object : n() {
            override fun a(message: String, severity: Int) = emit(GameEvent.Notice("游戏", message))
            override fun a(title: String, message: String) = emit(GameEvent.Notice(title, message))
            override fun a(message: String, loading: Boolean) = emit(GameEvent.Loading(message))
            override fun a(failure: Throwable) = emit(GameEvent.Error(failure.toString()))
        })
        engine.bQ.sendReports = false
        val menu = object : g() {
            override fun c(option: Int) = d(option)
            override fun d(option: Int) = post(Runnable {
                if (option == 20) showMainMenu() else selectMenuOption(option)
            })
            // 原版 m() 是地图收尾回调，不触发 Activity 或菜单生命周期变化。
            override fun m() = Unit
        }
        view = DesktopGameView(menu)
        engine.a(null, view, true)
        client = DesktopGameClient(engine, view, this)
        onLoading?.invoke("正在加载界面插件")
        pluginLoader = DesktopPluginLoader(DesktopPluginLoader.directory())
        val uiId = DesktopPluginPicker.initialUi()
        fullMap = System.getProperty("rw.fullMap")?.toBooleanStrict() ?: (uiId == "ai-agent")
        plugins = GdxPlugins(client, this, object : UiAssets {
            override fun image(name: String): ByteArray {
                require(name.matches(Regex("[a-z0-9_]+")))
                return Gdx.files.internal("res/drawable/$name.png").readBytes()
            }
        }, pluginLoader.loader, DesktopPluginPicker.selection(pluginLoader.loader, uiId), System.getProperty("rw.protocol"),
            extraServices = mapOf(
                FrameCapture::class.java to capture,
                GameProtocolHost::class.java to DesktopProtocolHost(engine, view, client),
            ))
        inGameMenu = InGameMenu(plugins.client, this, ::message, { title, canReturn, answer ->
            dialog(title, canReturn = canReturn) { decision, _ -> answer(decision) }
        }, ::exportMap) { ScriptEngine.getInstance().addScriptToQueue("mp.reinviteAsk();") }
        if (uiId == "librocket") DesktopNativeLibraries.initializeLibRocket(pluginLoader.loader)
        ui = GameUiController(plugins.client, this)
        ui.replace(plugins.createUi(uiId))
        val input = object : InputAdapter() {
            override fun keyDown(keycode: Int) = input(UiInput.KeyDown(keycode)) {
                val code = DesktopKeyboard.engineCode(keycode)
                if (gameKeys.add(code)) engine.b(code, true)
            }
            override fun keyUp(keycode: Int): Boolean {
                ui.input(UiInput.KeyUp(keycode))
                val code = DesktopKeyboard.engineCode(keycode)
                if (gameKeys.remove(code)) engine.b(code, false)
                return true
            }
            override fun keyTyped(character: Char) = ui.input(UiInput.Character(character))
            override fun touchDown(x: Int, y: Int, pointer: Int, button: Int) =
                input(UiInput.PointerDown(x, y, pointer, button)) {
                    pointerX = x.toFloat(); pointerY = y.toFloat()
                    if (gameButtons.add(button)) view.pointer.a(pointerX, pointerY, true, button + 1)
                }
            override fun touchUp(x: Int, y: Int, pointer: Int, button: Int): Boolean {
                ui.input(UiInput.PointerUp(x, y, pointer, button))
                if (gameButtons.remove(button)) view.pointer.a(x.toFloat(), y.toFloat(), false, button + 1)
                return true
            }
            override fun touchDragged(x: Int, y: Int, pointer: Int) =
                input(UiInput.PointerDrag(x, y, pointer)) { movePointer(x, y) }
            override fun mouseMoved(x: Int, y: Int) =
                input(UiInput.PointerMove(x, y)) { movePointer(x, y) }
            override fun scrolled(x: Float, y: Float) = input(UiInput.Scroll(x, y)) { engine.k((-y * 120).toInt()) }
            private fun input(event: UiInput, action: () -> Unit): Boolean {
                if (!ui.input(event)) action()
                return true
            }
        }
        gameInput = owner?.protect(input) ?: input
        Gdx.input.inputProcessor = gameInput
        resize(width, height)
        onLoading = null
    }

    private fun selectMenuOption(option: Int) {
        if (inGameMenu.select(option)) return
        when (option) {
            9 -> engine.bo = !engine.bo
            11 -> engine.ce?.h?.b()?.let(::message)
            22 -> { engine.cU = true; engine.bS.u = false }
            else -> message("当前引擎不支持菜单操作 $option")
        }
    }

    /** 桌面没有 Android Activity 可结束，原版退出菜单统一回到 libGDX 主菜单。 */
    private fun showMainMenu() {
        plugins.client.submit(GameCommand.LeaveGame()) { }
    }

    private fun exportMap(name: String) {
        val directory = "/SD/rusted_warfare_maps/"
        val maps = DesktopGameContentFiles(File(Storage.e(directory)), ".tmx")
        val target = maps.name(name)
        require(!maps.resolve(target).exists()) { "同名地图已存在" }
        val staged = "pending-${UUID.randomUUID()}.tmx"
        val source = maps.resolve(staged)
        try {
            engine.bL.b(engine.dl, directory + staged)
            maps.publish(staged, target, false)
        } catch (failure: com.corrodinggames.rts.game.b.f) {
            throw IOException(failure.message, failure)
        } finally {
            Files.deleteIfExists(java.nio.file.Paths.get(source.absolutePath))
        }
    }

    private fun movePointer(x: Int, y: Int) {
        pointerX = x.toFloat(); pointerY = y.toFloat()
        view.pointer.a(pointerX, pointerY)
    }
    private fun releaseGameInput() {
        // 菜单和失焦会接管后续事件；送给引擎的按下必须始终配对释放。
        if (::engine.isInitialized) gameKeys.forEach { engine.b(it, false) }
        gameKeys.clear()
        if (::view.isInitialized) gameButtons.forEach { view.pointer.a(pointerX, pointerY, false, it + 1) }
        gameButtons.clear()
    }
    private fun emit(event: GameEvent) {
        if (event is GameEvent.Loading) onLoading?.invoke(event.message)
        if (::client.isInitialized) post(Runnable { client.emit(event) })
        else Gdx.app.log("RustedWarfare", event.toString())
    }
    /** 在 GL 线程创建全地图 H.264 导出器，码率上限单位为 kbps。 */
    fun mapVideo(fps: Double, bitrateKbps: Int): DesktopMapVideo {
        check(!disposed && !engine.bX.B && engine.bG && engine.aq)
        return DesktopMapVideo(engine as com.corrodinggames.rts.game.i, renderer, videoBuffers,
            { ui.render(0f) }, fullMap, fps, bitrateKbps)
    }

    private fun renderGame(ticks: Float, millis: Int) {
        if (!fullMap || engine.bH || engine.bL == null) {
            engine.a(ticks, millis)
            return
        }
        val game = engine as com.corrodinggames.rts.game.i
        // 原版每帧从 cV、cY 重算缩放，按可操作区域居中，顶部给提示条留出空间。
        val zoom = minOf(game.cG / game.bL.i(), (game.cm - 152f).coerceAtLeast(1f) / game.bL.j())
        game.cV = zoom / game.cY
        if (game.cX != zoom) {
            game.cX = zoom
            game.k()
        }
        game.a((game.bL.i() - game.cE) / 2, (game.bL.j() - game.cB) / 2)
        val icons = game.bQ.showUnitIcons
        try {
            game.bQ.showUnitIcons = false
            game.a(ticks, millis)
        } finally {
            game.bQ.showUnitIcons = icons
        }
    }

    /** 按界面需要推进背景地图，刷新客户端后绘制界面，离开对局操作状态时释放游戏输入。 */
    override fun render() {
        if (disposed) return
        val millis = (Gdx.graphics.deltaTime * 1000).toInt().coerceAtLeast(1)
        val ticks = millis * 0.060000002f
        plugins.beforeFrame(Gdx.graphics.deltaTime)
        renderer.beginFrame()
        try {
            // aY 禁止原引擎自建游戏线程，每一帧只推进一次。
            // 经典 UI 请求原版背景地图，其余 UI 不推进被完全遮住的背景。
            if (engine.bG && (!engine.bH || ui.showsGameBackground)) renderGame(ticks, millis)
            else { engine.bX.b(ticks); engine.bN.a(ticks) }
        } finally { renderer.endFrame() }
        client.refresh()
        plugins.afterFrame(Gdx.graphics.deltaTime)
        val phase = plugins.client.snapshot().phase
        if (phase != GamePhase.PLAYING) {
            inGameMenu.invalidate()
            releaseGameInput()
        }
        ui.render(Gdx.graphics.deltaTime)
        textInput?.let {
            if (it.phase != phase) it.cancel()
            else { it.viewport.apply(); it.act(Gdx.graphics.deltaTime); it.draw() }
        }
        capture.endFrame()
    }
    /** 引擎就绪且窗口宽高均为正值时，同步渲染尺寸、引擎布局和界面。 */
    override fun resize(width: Int, height: Int) {
        if (!::engine.isInitialized || width <= 0 || height <= 0) return
        renderer.resize(width, height); engine.b(width, height); engine.X()
        if (::ui.isInitialized) ui.resize(width, height)
        textInput?.viewport?.update(width, height, true)
    }
    /** 释放已按下的游戏按键和鼠标按钮，并暂停已挂载的界面。 */
    override fun pause() {
        capture.pause()
        releaseGameInput()
        if (::ui.isInitialized) {
            ui.pause()
        }
    }
    /** 通知已挂载的界面恢复，游戏是否暂停由客户端维护。 */
    override fun resume() {
        capture.resume()
        if (::ui.isInitialized) {
            ui.resume()
        }
    }
    /** 仅首次释放时移除输入处理器，依次关闭界面、插件及加载器、客户端、音频和渲染资源。 */
    override fun dispose() {
        if (disposed) return
        disposed = true
        capture.close()
        HostResources.close(
            { if (::application.isInitialized) application.input.inputProcessor = null },
            { closeTextInput() },
            { releaseGameInput() },
            { if (::ui.isInitialized) ui.close() },
            { if (::plugins.isInitialized) plugins.close() },
            { if (::pluginLoader.isInitialized) pluginLoader.close() },
            { if (::client.isInitialized) client.close() },
            { if (::music.isInitialized) music.close() },
            { if (::sounds.isInitialized) sounds.close() },
            { if (::renderer.isInitialized) renderer.close() }
        )
    }
}
