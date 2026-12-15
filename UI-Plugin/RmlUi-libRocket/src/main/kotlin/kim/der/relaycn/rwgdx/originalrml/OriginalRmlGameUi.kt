package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Application
import com.badlogic.gdx.Files
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.utils.GdxRuntimeException
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.graphics.GameFonts
import kim.der.relaycn.rwgdx.ui.OriginalKeyBindings
import kotlin.math.roundToInt
import kim.der.relaycn.rwgdx.rmlui.RmlNative
import kim.der.relaycn.rwgdx.rmlui.RmlRenderer
import java.io.InputStream
import java.util.Properties

/** 保留原 RML/RCSS 的文档结构与相对路径，不生成替代菜单。 */
class OriginalRmlGameUi : GameUi, OriginalUiScriptHost {
    private lateinit var client: GameClient
    private lateinit var host: UiHost
    private var state = GameSnapshot()
    private var renderer: RmlRenderer? = null
    private var native = 0L
    private var paused = false
    private var document = "gui/mainMenu.rml"
    private val history = ArrayDeque<String>()
    private val scripts = ArrayDeque<String>()
    private val translations = Properties()
    private lateinit var interpreter: OriginalGameScripts
    private lateinit var bindings: OriginalKeyBindings
    private var minWidth = 0f
    private var minHeight = 0f
    private var scale = 1f
    /** 菜单需要宿主在界面下方绘制原版背景地图。 */
    override val showsGameBackground = true

    /** 读取初始游戏快照和本地化资源，建立脚本解释器与原生 RmlUi 上下文。 */
    override fun attach(client: GameClient, host: UiHost) {
        check(renderer == null)
        this.client = client; this.host = host; state = client.snapshot()
        bindings = OriginalKeyBindings(client, host, this)
        interpreter = OriginalGameScripts(client, this, ::invoke) { message -> host.post(Runnable { Gdx.app.error("OriginalRmlUi", message) }) }
        resource("translations/Strings.properties").reader("UTF-8").use { translations.load(it) }
        val localized = resource("translations/Strings_zh_cn.properties")
        if (localized.exists()) localized.reader("UTF-8").use { translations.load(it) }
        translations.setProperty("menus.settings.option.sendReports", kim.der.relaycn.rwgdx.host.CrashReporting.LABEL)
        createContext()
    }

    private fun createContext() {
        val target = RmlRenderer(::readResource) { action ->
            check(action.startsWith("script:")) { "Unexpected original RML action: $action" }
            // JNI 正在分发事件时只入队；DOM/切页必须等 native 栈返回。
            scripts.addLast(action.removePrefix("script:"))
        }
        renderer = target
        target.resize(host.width.coerceAtLeast(1), host.height.coerceAtLeast(1))
        native = RmlNative.create(target, GameFonts.resolve().readBytes(), host.width.coerceAtLeast(1), host.height.coerceAtLeast(1), host.density.coerceAtLeast(1f))
        open(document, false)
        drainScripts()
    }

    private fun readResource(path: String): ByteArray {
        val normalized = originalResourcePath(path)
        val bytes = resource(normalized).readBytes()
        if (!normalized.endsWith(".rml") && !normalized.endsWith(".rcss")) return bytes
        val source = bytes.toString(Charsets.UTF_8)
        val text = if (normalized.endsWith(".rcss")) originalStyle(source) else originalDocument(source) { expression ->
            if (expression.startsWith("i:")) {
                checkNotNull(translations.getProperty(expression.removePrefix("i:"))) { "Missing original translation: $expression" }
            } else interpreter.evaluate(expression)?.toString().orEmpty()
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    private fun resource(path: String): FileHandle {
        val internal = Gdx.files.internal(originalInternalPath(path, Gdx.app.type == Application.ApplicationType.Desktop))
        if (internal.exists()) return internal
        // 原版 Android 不含 RML 界面：读取插件 APK 携带的桌面 gui，或经父加载器读取宿主 APK 根目录资源。
        val loader = OriginalRmlGameUi::class.java.classLoader
        val bundled = listOf("rw-original/$path", path).firstOrNull { loader.getResource(it) != null } ?: return internal
        return ClassLoaderFileHandle(loader, bundled)
    }

    private fun invoke(name: String, args: List<Any?>): Any? = when (name) {
        "isIOS" -> Gdx.app.type == Application.ApplicationType.iOS
        "isDesktop" -> Gdx.app.type == Application.ApplicationType.Desktop
        "isMobile" -> Gdx.app.type == Application.ApplicationType.Android || Gdx.app.type == Application.ApplicationType.iOS
        "isLinux" -> System.getProperty("os.name").startsWith("Linux")
        "isMac" -> System.getProperty("os.name").startsWith("Mac")
        "isVersionBeta" -> false
        "getVersionName" -> "1.15"
        "fullVersionOnlyStyle" -> ""
        "open", "openAfterHelpPopup", "openIfNotDemo" -> { open(args.first() as String); null }
        "delayedOpenNoHistory" -> { open(args.first() as String, false); null }
        "backOrClose", "back" -> {
            open(history.lastOrNull() ?: "mainMenu.rml", false)
            history.removeLastOrNull()
            null
        }
        "showKeyBinding" -> bindings.show()
        "selectKey" -> bindings.select(args)
        "exit" -> host.requestExit()
        "askQuitGame" -> if (state.phase == GamePhase.PAUSED) submit(GameCommand.ResumeGame) else host.requestExit()
        "resumeNonMenu", "resume" -> { submit(GameCommand.ResumeGame); null }
        "setPageMinWidthAndHeight" -> {
            require(args.size == 2 && args.all { it is Double && it > 0 })
            minWidth = (args[0] as Double).toFloat()
            minHeight = (args[1] as Double).toFloat()
            resize(host.width, host.height)
            null
        }
        "onShowNewScreen" -> { Gdx.input.setOnscreenKeyboardVisible(false); null }
        else -> error("Original RML script is not implemented: $name($args), document=$document")
    }

    private fun open(path: String, remember: Boolean = true) {
        require(!path.contains("..") && !path.contains(':') && !path.startsWith('/')) { "Invalid original document: $path" }
        val next = if (path.startsWith("gui/")) path else "gui/$path"
        scripts.clear()
        RmlNative.loadDocumentPath(native, next)
        if (remember) history.addLast(document)
        document = next
        bindings.reset()
        // 没有声明最小尺寸的菜单也需要容纳原版居中标题和底部按钮。
        minWidth = 800f
        minHeight = 600f
        resize(host.width, host.height)
        interpreter.documentLoaded(next)
    }

    /** 在 `gui/` 下打开相对路径指向的文档，并将原页面记入返回历史。 */
    override fun openDocument(path: String) = open(path)
    /** 按元素 ID 读取当前原生文档中的指定属性。 */
    override fun getAttribute(elementId: String, name: String) = RmlNative.getAttribute(native, elementId, name)
    /** 按元素 ID 更新当前原生文档中的指定属性。 */
    override fun setAttribute(elementId: String, name: String, value: String) = RmlNative.setAttribute(native, elementId, name, value)
    /** 读取元素内部的 RML 标记，找不到元素时返回 `null`。 */
    override fun getInnerRml(elementId: String): String? {
        val markup = RmlNative.getInnerRml(native, elementId) ?: return null
        // 隐藏模板不发起图片请求，交给共用脚本填充时恢复原始字段。
        return if (elementId == "mapTemplateHolder") mapTemplate(markup) else markup
    }
    /** 用给定的 RML 标记替换目标元素的子内容。 */
    override fun setInnerRml(elementId: String, rml: String) = RmlNative.setInnerRml(native, elementId, rml)

    private fun drainScripts() {
        var count = 0
        while (scripts.isNotEmpty()) {
            check(count++ < 100) { "Original RML event loop in $document" }
            interpreter.execute(scripts.removeFirst())
        }
    }

    private fun submit(command: GameCommand) = client.submit(command) { result ->
        if (result is CommandResult.Rejected) Gdx.app.error("OriginalRmlUi", result.message)
    }

    /** 暂停时重新计算原版“继续”按钮，清除开局前的选图历史。 */
    override fun onSnapshot(snapshot: GameSnapshot) {
        val enteringPause = state.phase != GamePhase.PAUSED && snapshot.phase == GamePhase.PAUSED
        state = snapshot
        if (enteringPause) {
            history.clear()
            open("mainMenu.rml", false)
        }
    }
    /** 将游戏错误写入宿主日志，忽略其他事件。 */
    override fun onEvent(event: GameEvent) {
        if (event is GameEvent.Error) Gdx.app.error("OriginalRmlUi", event.message)
    }
    /** 原生上下文有效且宽高均为正值时，同步渲染器和文档的布局尺寸。 */
    override fun resize(width: Int, height: Int) {
        if (native == 0L || width <= 0 || height <= 0) return
        val density = host.density.coerceAtLeast(1f)
        val base = if (Gdx.app.type == Application.ApplicationType.Android) 1f / density else 1f
        scale = maxOf(base, minWidth / width, minHeight / height)
        val w = (width * scale).roundToInt()
        val h = (height * scale).roundToInt()
        renderer!!.resize(w, h)
        RmlNative.resize(native, w, h, density * scale)
    }
    private fun pointer(x: Int, y: Int) =
        RmlNative.pointerMove(native, (x * scale).toInt(), (y * scale).toInt())
    /** 菜单可见且上下文可用时更新解释器，在原生绘制前后分别执行排队的脚本。 */
    override fun render(deltaSeconds: Float) {
        if (paused || native == 0L || state.phase == GamePhase.PLAYING) return
        interpreter.update(deltaSeconds)
        drainScripts()
        val target = renderer!!
        target.begin()
        try { RmlNative.render(native) } finally { target.end() }
        drainScripts()
    }
    /** 对局中仅拦截返回键和 Esc 请求暂停。菜单中转交键盘、主触点和滚轮事件并处理脚本。 */
    override fun input(event: UiInput): Boolean {
        if (paused || native == 0L) return false
        val back = event is UiInput.KeyDown && (event.keyCode == Input.Keys.ESCAPE || event.keyCode == Input.Keys.BACK)
        if (state.phase == GamePhase.PLAYING) { if (back) submit(GameCommand.PauseGame); return back }
        if (event is UiInput.KeyDown && bindings.keyDown(event.keyCode)) return true
        when (event) {
            is UiInput.KeyDown -> if (back) RmlNative.escape(native) else RmlNative.key(native, event.keyCode, true)
            is UiInput.KeyUp -> RmlNative.key(native, event.keyCode, false)
            is UiInput.Character -> RmlNative.text(native, event.value.toString())
            is UiInput.PointerMove -> pointer(event.x, event.y)
            is UiInput.PointerDrag -> if (event.pointer == 0) pointer(event.x, event.y)
            is UiInput.PointerDown -> if (event.pointer == 0) { pointer(event.x, event.y); RmlNative.pointerButton(native, event.button, true) }
            is UiInput.PointerUp -> if (event.pointer == 0) { pointer(event.x, event.y); RmlNative.pointerButton(native, event.button, false) }
            is UiInput.Scroll -> RmlNative.scroll(native, event.x, event.y)
        }
        drainScripts()
        return true
    }
    /** 暂停菜单绘制和输入，将原生上下文的重建推迟到恢复时。 */
    override fun pause() { paused = true }
    /** 从暂停恢复时销毁旧上下文，清空待执行脚本并重新加载当前文档。 */
    override fun resume() { if (paused) { destroyContext(); scripts.clear(); createContext(); paused = false } }
    private fun destroyContext() {
        if (::bindings.isInitialized) bindings.reset()
        val old = native; native = 0
        try { if (old != 0L) RmlNative.destroy(old) } finally { renderer?.close(); renderer = null }
    }
    /** 销毁原生上下文和渲染器，清空脚本队列与页面历史。 */
    override fun close() { destroyContext(); scripts.clear(); history.clear() }
}

/** 经指定类加载器读取资源；DexClassLoader 可读取插件 APK 内的非类文件。 */
private class ClassLoaderFileHandle(private val loader: ClassLoader, path: String) : FileHandle(path, Files.FileType.Classpath) {
    override fun read(): InputStream = loader.getResourceAsStream(path()) ?: throw GdxRuntimeException("Original resource not found: ${path()}")
    override fun exists(): Boolean = loader.getResource(path()) != null
}
