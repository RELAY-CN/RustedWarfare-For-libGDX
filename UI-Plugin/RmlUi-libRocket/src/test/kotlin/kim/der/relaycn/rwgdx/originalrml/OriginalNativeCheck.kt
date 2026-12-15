package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.ui.OriginalKeyBindings
import kim.der.relaycn.rwgdx.rmlui.RmlCallbacks
import kim.der.relaycn.rwgdx.rmlui.RmlNative
import java.io.File
import java.util.Properties
import javax.imageio.ImageIO

/** 用实际 JNI 的文档、表单和事件分发运行原版页面，不要求测试机具备 GL 窗口。 */
object OriginalNativeCheck {
    @JvmStatic fun main(args: Array<String>) {
        val root = File(args.single())
        val translations = Properties()
        for (locale in listOf("", "_zh_cn")) {
            File(root, "assets/translations/Strings$locale.properties").reader().use { translations.load(it) }
        }
        val maps = File(root, "assets/maps/normal").listFiles()!!.filter { it.extension == "tmx" }.sorted()
        val commands = mutableListOf<GameCommand>()
        val requests = mutableListOf<GameContentRequest>()
        val client = object : GameClient, GameContent {
            override fun snapshot() = GameSnapshot(settings = listOf(
                GameSetting("showUnitWaypoints", "Waypoints", "true", SettingKind.BOOLEAN),
                GameSetting("showHp", "Health", "false", SettingKind.BOOLEAN)))
            override fun subscribe(listener: GameListener) = Subscription {}
            override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
                commands += command
                completion(CommandResult.Success)
            }
            override fun content() = GameContentSnapshot(
                capabilities = setOf(GameContentCapability.SCENARIOS, GameContentCapability.MODS,
                    GameContentCapability.KEY_BINDINGS, GameContentCapability.CHANGE_KEY_BINDINGS),
                keyBindings = listOf(GameContentSnapshot.KeyBinding("up", "Move & pan", listOf(GameContentSnapshot.KeyStroke("W"), null))),
                scenarios = maps.map { GameContentSnapshot.Scenario(it.name, it.nameWithoutExtension,
                    GameContentSnapshot.ScenarioKind.CAMPAIGN, "maps/normal/${it.name}") },
                mods = listOf(GameContentSnapshot.Mod("m", "模组 A", true, true)))
            override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) {
                requests += request
                completion(GameContentResult.Success)
            }
        }
        val host = object : UiHost {
            override val width = 800
            override val height = 600
            override val density = 1f
            override fun post(action: Runnable) = action.run()
            override fun requestExit() = error("意外退出")
            override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) = error(title)
        }
        var handle = 0L
        val events = ArrayDeque<String>()
        val errors = mutableListOf<String>()
        val images = mutableMapOf<Long, String>()
        val drawn = mutableSetOf<String>()
        val geometry = mutableMapOf<Long, FloatArray>()
        val boxes = mutableMapOf<Int, Pair<Int, Int>>()
        val dom = object : OriginalUiScriptHost {
            override fun openDocument(path: String) = RmlNative.loadDocumentPath(handle, "gui/$path")
            override fun getAttribute(elementId: String, name: String) = RmlNative.getAttribute(handle, elementId, name)
            override fun setAttribute(elementId: String, name: String, value: String) = RmlNative.setAttribute(handle, elementId, name, value)
            override fun getInnerRml(elementId: String) = RmlNative.getInnerRml(handle, elementId)?.let {
                if (elementId == "mapTemplateHolder") mapTemplate(it) else it
            }
            override fun setInnerRml(elementId: String, rml: String) = RmlNative.setInnerRml(handle, elementId, rml)
        }
        val bindings = OriginalKeyBindings(client, host, dom)
        lateinit var interpreter: OriginalGameScripts
        interpreter = OriginalGameScripts(client, dom, { name, params ->
            when (name) {
                "isDesktop" -> true
                "isIOS", "isMobile", "isLinux", "isMac", "isVersionBeta" -> false
                "getVersionName" -> "1.15"
                "fullVersionOnlyStyle" -> ""
                "onShowNewScreen", "setPageMinWidthAndHeight" -> null
                "showKeyBinding" -> bindings.show()
                "selectKey" -> bindings.select(params)
                "open", "delayedOpenNoHistory" -> {
                    val path = params.first() as String
                    bindings.reset()
                    dom.openDocument(path)
                    interpreter.documentLoaded(path)
                }
                else -> error("Unexpected script $name")
            }
        }, { error(it) })
        val callbacks = object : RmlCallbacks {
            var id = 1L
            override fun readFile(path: String): ByteArray {
                val name = originalResourcePath(path)
                val source = File(root, originalInternalPath(name, true)).readText()
                return (if (name.endsWith(".rcss")) originalStyle(source) else originalDocument(source) {
                    if (it.startsWith("i:")) checkNotNull(translations.getProperty(it.drop(2))) { it }
                    else interpreter.evaluate(it)?.toString().orEmpty()
                }).toByteArray()
            }
            override fun onAction(id: String) { println(id); events.addLast(id.removePrefix("script:")) }
            override fun log(level: Int, message: String) {
                if (level in 1..3) { errors += message; println(message) }
            }
            override fun loadTexture(path: String): LongArray {
                val name = originalResourcePath(path)
                val image = ImageIO.read(File(root, originalInternalPath(name, true)))
                images[id] = name
                return longArrayOf(id++, image.width.toLong(), image.height.toLong())
            }
            override fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long) {
                images[texture]?.let { drawn += it }
                if (images[texture] != "gui/widgets.png") return
                // 滚动条也用这张图集。检查原版 512px 图集中复选框的两个切片。
                val v = geometry.getValue(handle)
                val left = (v[6] * 512).toInt()
                val top = (v[7] * 512).toInt()
                if (left == 407 && (top == 60 || top == 90))
                    boxes.putIfAbsent(top, (x + v[0] + 15).toInt() to (y + v[1] + 15).toInt())
            }
            override fun compileGeometry(vertices: FloatArray, indices: IntArray) = (id++).also { geometry[it] = vertices }
            override fun generateTexture(rgba: ByteArray, width: Int, height: Int) = id++
            override fun releaseGeometry(handle: Long) { geometry.remove(handle) }
            override fun releaseTexture(handle: Long) { images.remove(handle) }
            override fun enableScissor(enabled: Boolean) = Unit
            override fun setScissor(x: Int, y: Int, width: Int, height: Int) = Unit
            override fun setTransform(matrix: FloatArray?) = Unit
            override fun keyboard(visible: Boolean) = Unit
        }
        fun open(page: String, mode: String? = null) {
            drawn.clear()
            boxes.clear()
            interpreter.execute("open('$page.rml', " + (mode?.let { "'$it'" } ?: "null") + ")")
            repeat(3) {
                while (events.isNotEmpty()) interpreter.execute(events.removeFirst())
                RmlNative.render(handle)
            }
            println("$page drew ${drawn.take(5)}")
        }
        handle = RmlNative.create(callbacks, File(root, "font/DroidSansFallback.ttf").readBytes(), host.width, host.height, host.density)
        try {
            open("mainMenu")
            check("res/drawable/title.png" in drawn)
            open("singleplayer")
            open("levelSelect", "maps/normal")
            check(maps.isNotEmpty() && maps.all { it.name in dom.getInnerRml("mapHolder").orEmpty() })
            check(drawn.any { it.startsWith("maps/normal/") })
            // 地图进入 DOM 并不代表用户能点到它。实际命中第一张缩略图并进入关卡设置。
            RmlNative.pointerMove(handle, 200, 180)
            RmlNative.pointerButton(handle, 0, true)
            RmlNative.pointerButton(handle, 0, false)
            check(events.firstOrNull()?.contains("levelOptions.rml") == true) { "800x600 地图不可点击: $events" }
            while (events.isNotEmpty()) interpreter.execute(events.removeFirst())
            check(interpreter.evaluate("mode") == "maps/normal/${maps.first().name}")
            open("mods")
            check("模组 A" in dom.getInnerRml("modList").orEmpty())
            check(dom.getAttribute("mod-0", "checked") != null)
            open("settingsPlaceholder")
            check(dom.getAttribute("showUnitWaypoints", "checked") != null)
            check(dom.getInnerRml("showUnitWaypoints").isNullOrEmpty()) { "标签会覆盖复选框" }
            check(dom.getAttribute("showHp", "checked") == null)
            check(boxes.keys == setOf(60, 90)) { "缺少复选框图像 $boxes" }
            val (x, y) = boxes.getValue(90)
            RmlNative.pointerMove(handle, x, y)
            RmlNative.pointerButton(handle, 0, true)
            RmlNative.pointerButton(handle, 0, false)
            interpreter.execute("saveSettings()")
            check(commands.single() == GameCommand.ApplySettings(mapOf("showUnitWaypoints" to "false", "showHp" to "false"))) { "$boxes $commands" }
            open("settingsKeyBinding")
            check(dom.getInnerRml("key-0-0") == "W")
            val select = checkNotNull(dom.getAttribute("key-0-0", "onclick"))
            interpreter.execute(select)
            check(bindings.keyDown(Input.Keys.ESCAPE) && requests.isEmpty())
            check(dom.getInnerRml("key-0-0") == "W")
            interpreter.execute(select)
            check(bindings.keyDown(Input.Keys.FORWARD_DEL))
            check(requests.single() == GameContentRequest.BindKey("up", 0, null))
            open("multiplayerLobby")
            check(dom.getAttribute("refreshButton", "disabled") != null)
            check(errors.isEmpty()) { errors.size }
            println("PASS: original RmlUi documents, ${maps.size} campaign maps, thumbnails, mods, checkbox input, key bindings and lobby")
        } finally { RmlNative.destroy(handle) }
    }
}
