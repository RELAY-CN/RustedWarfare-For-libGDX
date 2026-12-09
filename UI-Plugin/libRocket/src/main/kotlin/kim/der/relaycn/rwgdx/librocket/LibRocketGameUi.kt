package kim.der.relaycn.rwgdx.librocket

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import java.io.File
import java.util.Properties

/** 原版文档和 JNI 上下文由本插件持有，游戏操作仅提交 Framework 命令。 */
class LibRocketGameUi : GameUi, OriginalUiScriptHost, OriginalUiScripts {
    private lateinit var client: GameClient
    private lateinit var host: UiHost
    private var rocket: NativeRocket? = null
    private var state = GameSnapshot()
    private var paused = false
    private var closed = false
    private val strings = Properties()
    private val expressions = Regex("\\$\\{([^}]+)}")
    private lateinit var interpreter: OriginalGameScripts
    private val scripts = ArrayDeque<String>()
    override val showsGameBackground = true

    override fun attach(client: GameClient, host: UiHost) {
        check(rocket == null && !closed)
        LibRocketPlugin.requireSupportedPlatform()
        check(Gdx.app.type == Application.ApplicationType.Desktop) {
            "libRocket requires the original desktop rocketConnector JNI library; Android is not supported"
        }
        this.client = client; this.host = host; state = client.snapshot()
        interpreter = OriginalGameScripts(client, this, ::invoke) { message -> host.post(Runnable { Gdx.app.error("libRocket", message) }) }
        // 与引擎共用安装目录中的原版资源，避免插件另带一份字体、文档和地图。
        val resources = File(".").canonicalFile
        check(File(resources, "assets/gui/mainMenu.rml").isFile) {
            "Original UI assets missing: run the game from its installation directory ($resources)"
        }
        File(resources, "assets/translations/Strings.properties").inputStream().use { strings.load(it) }
        val chinese = File(resources, "assets/translations/Strings_zh_cn.properties")
        if (chinese.isFile) chinese.inputStream().use { strings.load(it) }
        val native = try { NativeRocket(resources) } catch (failure: LinkageError) {
            throw IllegalStateException("libRocket cannot load the original rocketConnector native library. Configure java.library.path for this desktop architecture.", failure)
        }
        rocket = native
        try {
            native.event = { scripts.addLast(it) }
            native.loaded = ::documentLoaded
            native.translate = ::translate
            native.documentPrefix = File(resources, "assets/gui").absolutePath + File.separator
            native.setup()
            resize(host.width, host.height)
            listOf("Delicious-Roman.otf", "Delicious-Italic.otf", "Delicious-Bold.otf",
                "Delicious-BoldItalic.otf", "Roboto-Regular.ttf", "Roboto-Bold.ttf").forEach {
                native.loadFont(File(resources, "font/$it").absolutePath)
            }
            native.loadFont(File(resources, "font/NotoSansCJKsc-Regular.otf").absolutePath, "notoSans")
            native.loadFont(File(resources, "font/DroidSansFallback.ttf").absolutePath, "fallback")
            openDocument("mainMenu.rml")
        } catch (failure: Throwable) {
            native.close(); rocket = null
            throw failure
        }
    }

    override fun openDocument(path: String) {
        require(Regex("[A-Za-z0-9_-]+\\.rml").matches(path)) { "Invalid original document: $path" }
        checkNotNull(rocket).setDocument(if (path == "settingsPlaceholder.rml") "settings.rml" else path)
    }

    override fun getAttribute(elementId: String, name: String): String? {
        val target = rocket?.getActiveElementById(elementId) ?: return null
        return when (name) { "checked" -> if (target.checkbox) "true" else null; "value" -> target.value; else -> target.getAttribute(name) }
    }
    override fun setAttribute(elementId: String, name: String, value: String) {
        if (name == "checked") element(elementId).setCheckbox(value.toBooleanStrict())
        else element(elementId).setAttribute(name, value)
    }
    override fun getInnerRml(elementId: String) = rocket?.getActiveElementById(elementId)?.innerRML
    override fun setInnerRml(elementId: String, rml: String) = element(elementId).setInnerRML(rml)
    private fun element(id: String) = checkNotNull(rocket?.getActiveElementById(id)) { "Original document element missing: $id" }

    override fun execute(script: String) = interpreter.execute(script)

    private fun invoke(name: String, args: List<Any?>): Any? = when (name) {
        "isIOS", "isMobile", "isVersionBeta" -> false
        "isDesktop" -> true
        "isLinux" -> System.getProperty("os.name").startsWith("Linux")
        "isMac" -> System.getProperty("os.name").startsWith("Mac")
        "getVersionName" -> "1.15"
        "fullVersionOnlyStyle" -> ""
        "onShowNewScreen" -> Gdx.input.setOnscreenKeyboardVisible(false)
        "exit", "askQuitGame" -> host.requestExit()
        "resumeNonMenu", "resume" -> submit(GameCommand.ResumeGame)
        "back", "backOrClose" -> rocket?.backToLastDocument()
        "open", "openAfterHelpPopup", "openIfNotDemo", "delayedOpenNoHistory" -> openDocument(args.first() as String)
        "setPageMinWidthAndHeight" -> { require(args.size == 2 && args.all { it is Double && it > 0 }); null }
        else -> error("Original UI script is not connected to Framework: $name($args)")
    }

    private fun submit(command: GameCommand) = client.submit(command) { result ->
        host.post(Runnable { if (result is CommandResult.Rejected) Gdx.app.error("libRocket", result.message) })
    }

    private fun translate(text: String): String = expressions.replace(text) { match ->
        val expression = match.groupValues[1]
        if (expression.startsWith("i:")) strings.getProperty(expression.substring(2))
            ?: error("Original UI translation missing: $expression")
        else interpreter.evaluate(expression)?.toString().orEmpty()
    }

    override fun documentLoaded(path: String) = interpreter.documentLoaded(path)
    override fun update(deltaSeconds: Float) = interpreter.update(deltaSeconds)
    override fun onSnapshot(snapshot: GameSnapshot) { state = snapshot }
    override fun onEvent(event: GameEvent) {
        if (event is GameEvent.Error) Gdx.app.error("libRocket", event.message)
    }
    override fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) rocket?.setDimensionsWrap(width, height)
    }
    override fun render(deltaSeconds: Float) {
        if (!closed && !paused && state.phase != GamePhase.PLAYING) {
            rocket?.frame(deltaSeconds)
            var count = 0
            while (scripts.isNotEmpty()) { check(count++ < 100) { "Original UI event loop" }; execute(scripts.removeFirst()) }
        }
    }
    override fun input(event: UiInput): Boolean {
        val native = rocket ?: return false
        if (closed || paused) return false
        if (state.phase == GamePhase.PLAYING) {
            if (event is UiInput.KeyDown && event.keyCode in listOf(Input.Keys.ESCAPE, Input.Keys.BACK)) {
                submit(GameCommand.PauseGame); return true
            }
            return false
        }
        val modifiers = (if (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)) 2 else 0) or
            (if (Gdx.input.isKeyPressed(Input.Keys.CONTROL_LEFT) || Gdx.input.isKeyPressed(Input.Keys.CONTROL_RIGHT)) 1 else 0) or
            (if (Gdx.input.isKeyPressed(Input.Keys.ALT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.ALT_RIGHT)) 4 else 0)
        when (event) {
            is UiInput.KeyDown -> RocketInput.key(event.keyCode)?.let { native.processKeyDown(it, modifiers) } ?: return false
            is UiInput.KeyUp -> RocketInput.key(event.keyCode)?.let { native.processKeyUp(it, modifiers) } ?: return false
            is UiInput.Character -> if (!event.value.isISOControl()) native.processTextInputChar(event.value.code)
            is UiInput.PointerMove -> native.mouseMove(event.x, event.y, modifiers)
            is UiInput.PointerDrag -> native.mouseMove(event.x, event.y, modifiers)
            is UiInput.PointerDown -> { native.mouseMove(event.x, event.y, modifiers); RocketInput.button(event.button)?.let { native.processMouseButtonDown(it, modifiers) } ?: return false }
            is UiInput.PointerUp -> { native.mouseMove(event.x, event.y, modifiers); RocketInput.button(event.button)?.let { native.processMouseButtonUp(it, modifiers) } ?: return false }
            is UiInput.Scroll -> native.processMouseWheel(event.y.toInt(), modifiers)
        }
        return true
    }
    override fun pause() { paused = true }
    override fun resume() { paused = false }
    override fun close() {
        if (closed) return
        closed = true
        rocket?.close(); rocket = null
    }
}
