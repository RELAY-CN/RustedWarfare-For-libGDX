package kim.der.relaycn.rwgdx.librocket

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.ui.OriginalKeyBindings
import kim.der.relaycn.rwgdx.ui.originalPluginSettings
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
    private val expressions = Regex("\\$\\{([^}]+)\\}")
    private lateinit var bindings: OriginalKeyBindings
    private lateinit var interpreter: OriginalGameScripts
    private val scripts = ArrayDeque<String>()
    /** 菜单需要宿主在界面下方绘制原版背景地图。 */
    override val showsGameBackground = true

    /** 检查桌面平台和原版资源，初始化脚本、翻译及 libRocket 原生界面。 */
    override fun attach(client: GameClient, host: UiHost) {
        check(rocket == null && !closed)
        LibRocketPlugin.requireSupportedPlatform()
        check(Gdx.app.type == Application.ApplicationType.Desktop) {
            "libRocket requires the original desktop rocketConnector JNI library; Android is not supported"
        }
        this.client = client; this.host = host; state = client.snapshot()
        bindings = OriginalKeyBindings(client, host, this)
        interpreter = OriginalGameScripts(client, this, ::invoke) { message -> host.post(Runnable { Gdx.app.error("libRocket", message) }) }
        // 与引擎共用安装目录中的原版资源，避免插件另带一份字体、文档和地图。
        val resources = File(".").canonicalFile
        check(File(resources, "assets/gui/mainMenu.rml").isFile) {
            "Original UI assets missing: run the game from its installation directory ($resources)"
        }
        File(resources, "assets/translations/Strings.properties").reader(Charsets.UTF_8).use { strings.load(it) }
        val chinese = File(resources, "assets/translations/Strings_zh_cn.properties")
        if (chinese.isFile) chinese.reader(Charsets.UTF_8).use { strings.load(it) }
        strings.setProperty("menus.settings.option.sendReports", kim.der.relaycn.rwgdx.host.CrashReporting.LABEL)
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
            openDocument(if (state.phase == GamePhase.PAUSED) "settings.rml" else "mainMenu.rml")
        } catch (failure: Throwable) {
            native.close(); rocket = null
            throw failure
        }
    }

    /** 仅接受不含目录的 RML 文件名，设置占位页会转到 `settings.rml`。 */
    override fun openDocument(path: String) {
        require(Regex("[A-Za-z0-9_-]+\\.rml").matches(path)) { "Invalid original document: $path" }
        checkNotNull(rocket).setDocument(if (path == "settingsPlaceholder.rml") "settings.rml" else path)
    }

    /** 读取活动文档的元素属性。元素缺失或复选框未勾选时，对应查询返回 `null`。 */
    override fun getAttribute(elementId: String, name: String): String? {
        val target = rocket?.getActiveElementById(elementId) ?: return null
        return when (name) { "checked" -> if (target.checkbox) "true" else null; "value" -> target.value; else -> target.getAttribute(name) }
    }
    /** 修改活动文档的元素属性，`checked` 只接受 `true` 或 `false`。 */
    override fun setAttribute(elementId: String, name: String, value: String) {
        if (name == "checked") element(elementId).setCheckbox(value.toBooleanStrict())
        else element(elementId).setAttribute(name, value)
    }
    /** 读取活动文档中元素的内部 RML，元素不存在时返回 `null`。 */
    override fun getInnerRml(elementId: String) = rocket?.getActiveElementById(elementId)?.innerRML
    /** 替换元素内部的 RML，找不到目标元素时抛出异常。 */
    override fun setInnerRml(elementId: String, rml: String) = element(elementId).setInnerRML(rml)
    private fun element(id: String) = checkNotNull(rocket?.getActiveElementById(id)) { "Original document element missing: $id" }

    /** 将原版界面的事件脚本交给共享解释器执行。 */
    override fun execute(script: String) = interpreter.execute(script)

    private fun invoke(name: String, args: List<Any?>): Any? = when (name) {
        "isIOS", "isMobile", "isVersionBeta" -> false
        "isDesktop" -> true
        "isLinux" -> System.getProperty("os.name").startsWith("Linux")
        "isMac" -> System.getProperty("os.name").startsWith("Mac")
        "getVersionName" -> "1.15"
        "fullVersionOnlyStyle" -> ""
        "onShowNewScreen" -> Gdx.input.setOnscreenKeyboardVisible(false)
        "showKeyBinding" -> bindings.show()
        "selectKey" -> bindings.select(args)
        "exit" -> host.requestExit()
        "askQuitGame" -> if (state.phase == GamePhase.PAUSED) submit(GameCommand.ResumeGame) else host.requestExit()
        "resumeNonMenu", "resume" -> submit(GameCommand.ResumeGame)
        "back", "backOrClose" -> if (state.phase == GamePhase.PAUSED && rocket?.activeDocument?.documentPath == "settings.rml") {
            submit(GameCommand.ResumeGame)
        } else rocket?.backToLastDocument()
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

    /** 在文档可用后通知解释器初始化对应页面。 */
    override fun documentLoaded(path: String) {
        bindings.reset()
        if (path == "settings.rml") {
            val fields = originalPluginSettings(client.snapshot().settings)
            if (fields.isNotEmpty()) {
                // 原版 JNI 只能克隆既有容器。先替换克隆的内容，避免重复挂载原控件和事件。
                val form = checkNotNull(element("scrollDiv").findByTagName("form"))
                val group = checkNotNull(form.findByClassName("checkboxDiv")).clone()
                try {
                    group.classNames = "group"
                    group.setInnerRML(fields)
                    form.appendChild(group)
                } finally { group.removeReference() }
            }
        }
        interpreter.documentLoaded(path)
    }
    /** 按经过的秒数推进原版菜单脚本。 */
    override fun update(deltaSeconds: Float) = interpreter.update(deltaSeconds)
    /** 局内设置和退局均从新文档开始，避免返回已结束的选图流程。 */
    override fun onSnapshot(snapshot: GameSnapshot) {
        val previous = state.phase
        state = snapshot
        if (previous == snapshot.phase) return
        if (snapshot.phase == GamePhase.PAUSED || snapshot.phase == GamePhase.MENU &&
            (previous == GamePhase.PLAYING || previous == GamePhase.PAUSED)) {
            scripts.clear()
            openDocument(if (snapshot.phase == GamePhase.PAUSED) "settings.rml" else "mainMenu.rml")
            rocket?.clearHistory()
        }
    }
    /** 将游戏错误写入 libRocket 日志，忽略其他事件。 */
    override fun onEvent(event: GameEvent) {
        if (event is GameEvent.Error) Gdx.app.error("libRocket", event.message)
    }
    /** 仅在宽高均为正值时更新原生界面的尺寸。 */
    override fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) rocket?.setDimensionsWrap(width, height)
    }
    /** 菜单处于活动状态时绘制一帧，帧后执行排队脚本，超过 100 条时报告事件循环异常。 */
    override fun render(deltaSeconds: Float) {
        if (!closed && !paused && state.phase != GamePhase.PLAYING) {
            update(deltaSeconds)
            rocket?.frame(deltaSeconds)
            var count = 0
            while (scripts.isNotEmpty()) { check(count++ < 100) { "Original UI event loop" }; execute(scripts.removeFirst()) }
        }
    }
    /** 对局输入交给原版引擎。菜单中将键鼠输入及修饰键状态交给原生界面。 */
    override fun input(event: UiInput): Boolean {
        val native = rocket ?: return false
        if (closed || paused) return false
        if (state.phase == GamePhase.PLAYING) return false
        if (event is UiInput.KeyDown && bindings.keyDown(event.keyCode)) return true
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
    /** 暂停菜单输入与绘制，保留当前原生界面。 */
    override fun pause() { paused = true }
    /** 解除暂停，继续使用原有的原生界面。 */
    override fun resume() { paused = false }
    /** 停止处理输入和渲染，关闭并解除对原生界面的引用。 */
    override fun close() {
        if (closed) return
        closed = true
        if (::bindings.isInitialized) bindings.reset()
        rocket?.close(); rocket = null
    }
}
