package kim.der.relaycn.rwgdx.librocket

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.ui.OriginalKeyBindings
import kim.der.relaycn.rwgdx.ui.OriginalMultiplayer
import kim.der.relaycn.rwgdx.ui.OriginalViewport
import kim.der.relaycn.rwgdx.ui.originalPluginSettings
import java.io.File
import java.util.Properties

/** 原版文档和 JNI 上下文由本插件持有，游戏操作仅提交 Framework 命令。 */
class LibRocketGameUi : GameUi, OriginalUiScriptHost, OriginalUiScripts {
    private lateinit var client: GameClient
    private lateinit var host: UiHost
    private var rocket: NativeRocket? = null
    private val viewport = OriginalViewport()
    private var state = GameSnapshot()
    private var paused = false
    private var closed = false
    private val strings = Properties()
    private val expressions = Regex("\\$\\{([^}]+)\\}")
    private lateinit var bindings: OriginalKeyBindings
    private lateinit var interpreter: OriginalGameScripts
    private lateinit var multiplayer: OriginalMultiplayer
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
            multiplayer = OriginalMultiplayer(client, this, { File(native.documentPrefix, it).readText() }, ::submit)
            native.setup()
            resize(host.width, host.height)
            listOf("Delicious-Roman.otf", "Delicious-Italic.otf", "Delicious-Bold.otf",
                "Delicious-BoldItalic.otf", "Roboto-Regular.ttf", "Roboto-Bold.ttf").forEach {
                native.loadFont(File(resources, "font/$it").absolutePath)
            }
            native.loadFont(File(resources, "font/NotoSansCJKsc-Regular.otf").absolutePath, "notoSans")
            native.loadFont(File(resources, "font/DroidSansFallback.ttf").absolutePath, "fallback")
            openDocument(when (state.phase) {
                GamePhase.ROOM -> "battleroom.rml"
                GamePhase.CONNECTING -> "multiplayerLobby.rml"
                GamePhase.PAUSED -> "settings.rml"
                else -> "mainMenu.rml"
            })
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
    override fun setInnerRml(elementId: String, rml: String) {
        val target = element(elementId)
        // libRocket 1.x 直接移除已布局的下拉框会让后续控件尺寸归零，先让选择框退出布局。
        if (elementId == "mpDialog") {
            for (child in target.allNestedChildren) {
                if (child is com.Element && child.tagName == "select") child.setProperty("display", "none")
            }
        }
        target.setInnerRML(rml)
        // 动态填入的按钮和选项晚于文档首次字体扫描，中文不能沿用拉丁字库。
        if (rml.any { it.code > 255 }) {
            target.loadCharsetIfNeeded(rml)
            checkNotNull(rocket).a(target, true)
        }
    }
    private fun element(id: String) = checkNotNull(rocket?.getActiveElementById(id)) { "Original document element missing: $id" }

    /** 将原版界面的事件脚本交给共享解释器执行。 */
    override fun execute(script: String) = interpreter.execute(script)

    private fun invoke(name: String, args: List<Any?>): Any? = when (name) {
        "isIOS", "isMobile", "isVersionBeta" -> false
        "isDesktop" -> true
        "isLinux" -> System.getProperty("os.name").startsWith("Linux")
        "isMac" -> System.getProperty("os.name").startsWith("Mac")
        "getVersionName" -> "1.15"
        "i" -> checkNotNull(strings.getProperty(args.single() as String)) { "Original UI translation missing: $args" }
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
        "setPageMinWidthAndHeight" -> {
            viewport.setMinimum(args)
            resize(host.width, host.height)
            null
        }
        else -> multiplayer.invoke(name, args)
    }

    private fun submit(command: GameCommand) {
        val document = rocket?.activeDocument
        client.submit(command) { result ->
            if (result is CommandResult.Rejected) host.post(Runnable {
                Gdx.app.error("libRocket", result.message)
                // 回调可能晚于退房或切页，不能把旧错误写进新房间。
                if (document != null && rocket?.activeDocument === document && !paused) {
                    multiplayer.message(result.message, failure = true)
                }
            })
        }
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
        viewport.reset()
        resize(host.width, host.height)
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
        multiplayer.loaded("gui/$path")
        interpreter.documentLoaded(path)
    }
    /** 在原生文档更新前应用脚本提交和目录刷新结果。 */
    override fun update(deltaSeconds: Float) {
        interpreter.update(deltaSeconds)
        multiplayer.update()
    }
    /** 开局、退房和局内设置切页时清除上一页仍排队的事件和返回历史。 */
    override fun onSnapshot(snapshot: GameSnapshot) {
        val previous = state.phase
        state = snapshot
        val native = rocket ?: return
        val next = multiplayer.onSnapshot("gui/${native.activeDocumentPath}", previous, snapshot.phase) ?: return
        scripts.clear()
        openDocument(next)
        native.clearHistory()
    }
    /** 在大厅或房间显示通知与聊天，同时记录游戏错误。 */
    override fun onEvent(event: GameEvent) {
        if (event is GameEvent.Error) Gdx.app.error("libRocket", event.message)
        if (rocket != null) multiplayer.onEvent(state.phase, event)
    }
    /** 仅在宽高均为正值时更新原生界面的尺寸。 */
    override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        viewport.resize(width, height)
        rocket?.setDimensionsWrap(viewport.width, viewport.height)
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
        if (event is UiInput.KeyDown) {
            if (bindings.keyDown(event.keyCode)) return true
            val back = event.keyCode == Input.Keys.ESCAPE || event.keyCode == Input.Keys.BACK
            if ((back || event.keyCode == Input.Keys.ENTER || event.keyCode == Input.Keys.NUMPAD_ENTER) && multiplayer.key(back)) return true
        }
        val modifiers = (if (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)) 2 else 0) or
            (if (Gdx.input.isKeyPressed(Input.Keys.CONTROL_LEFT) || Gdx.input.isKeyPressed(Input.Keys.CONTROL_RIGHT)) 1 else 0) or
            (if (Gdx.input.isKeyPressed(Input.Keys.ALT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.ALT_RIGHT)) 4 else 0)
        fun pointer(x: Int, y: Int) = native.mouseMove(viewport.coordinate(x), viewport.coordinate(y), modifiers)
        when (event) {
            is UiInput.KeyDown -> RocketInput.key(event.keyCode)?.let { native.processKeyDown(it, modifiers) } ?: return false
            is UiInput.KeyUp -> RocketInput.key(event.keyCode)?.let { native.processKeyUp(it, modifiers) } ?: return false
            is UiInput.Character -> if (!event.value.isISOControl()) native.processTextInputChar(event.value.code)
            is UiInput.PointerMove -> pointer(event.x, event.y)
            is UiInput.PointerDrag -> pointer(event.x, event.y)
            is UiInput.PointerDown -> {
                pointer(event.x, event.y)
                native.processMouseButtonDown(RocketInput.button(event.button) ?: return false, modifiers)
            }
            is UiInput.PointerUp -> {
                pointer(event.x, event.y)
                native.processMouseButtonUp(RocketInput.button(event.button) ?: return false, modifiers)
            }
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
