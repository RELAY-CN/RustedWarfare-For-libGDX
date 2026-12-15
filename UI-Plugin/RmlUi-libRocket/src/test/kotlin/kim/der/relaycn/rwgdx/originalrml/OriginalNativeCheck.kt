package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.ui.OriginalKeyBindings
import kim.der.relaycn.rwgdx.plugin.UiAssets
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

        // 同一 JNI 在独立的移动文档上做命中测试，确保不读取桌面 gui。
        val gameMaps = maps.map { GameMap("maps/normal/${it.name}", it.nameWithoutExtension) }
        var rejectSettings = false
        val mobile = object : GameClient by client, GameContent by client {
            override fun snapshot() = client.snapshot().copy(maps = gameMaps +
                GameMap("maps/menu_background/test.tmx", "背景不能选中"),
                settings = client.snapshot().settings + GameSetting("musicVolume", "音量", "0.5", SettingKind.NUMBER))
            override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
                commands += command
                completion(if (rejectSettings && command is GameCommand.ApplySettings)
                    CommandResult.Rejected("未能保存") else CommandResult.Success)
            }
        }
        val posted = ArrayDeque<Runnable>()
        var inputResult: ((String?) -> Unit)? = null
        val touchHost = object : UiHost by host {
            override fun post(action: Runnable) { posted.addLast(action) }
            override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) {
                inputResult = completed
            }
        }
        val menu = AndroidMenu(mobile, touchHost, translations)
        val assets = object : UiAssets {
            override fun image(name: String): ByteArray {
                val file = if (name == "btn_black" || name == "btn_orange") "$name.9.png" else "$name.png"
                return File(root, "res/drawable/$file").readBytes()
            }
        }
        val thumbnailY = mutableMapOf<String, Float>()
        val touchCallbacks = object : RmlCallbacks by callbacks {
            override fun readFile(path: String) = mobileResource(path, assets) { File(root, "assets/$it").readBytes() }
            override fun loadTexture(path: String): LongArray {
                val image = ImageIO.read(readFile(path).inputStream())
                images[callbacks.id] = path
                return longArrayOf(callbacks.id++, image.width.toLong(), image.height.toLong())
            }
            override fun onAction(id: String) = menu.enqueue(id)
            override fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long) {
                callbacks.renderGeometry(handle, x, y, texture)
                val path = images[texture] ?: return
                if (path.endsWith("_map.png")) thumbnailY[path] = y + geometry.getValue(handle)[1]
            }
        }
        fun draw() {
            while (posted.isNotEmpty()) posted.removeFirst().run()
            repeat(2) { menu.update(); RmlNative.render(handle) }
        }
        fun drag(x: Int, y: Int, toX: Int, toY: Int) {
            menu.input(UiInput.PointerDown(x, y, 0, 0))
            menu.input(UiInput.PointerDrag(toX, toY, 0))
            menu.input(UiInput.PointerUp(toX, toY, 0, 0))
            draw()
        }
        fun tap(x: Int, y: Int) {
            menu.input(UiInput.PointerDown(x, y, 0, 0))
            menu.input(UiInput.PointerUp(x, y, 0, 0))
            draw()
        }
        drawn.clear()
        commands.clear()
        handle = RmlNative.create(touchCallbacks, File(root, "font/DroidSansFallback.ttf").readBytes(), 800, 600, 1f)
        try {
            menu.bind(handle)
            draw()
            check(drawn.any { it.endsWith("title.png") })
            tap(400, 190)
            check(menu.page == GamePage.SINGLE_PLAYER) { menu.page }
            tap(400, 80)
            check(menu.page == GamePage.CAMPAIGN)
            val markup = dom.getInnerRml("page").orEmpty()
            check("背景不能选中" !in markup && gameMaps.all { it.title in markup })
            check(thumbnailY.values.count { it in 100f..500f } >= 6) { "选图首屏应至少有两行三列 $thumbnailY" }
            drag(135, 270, 135, 145)
            check(commands.isEmpty()) { "拖动误触地图 $commands" }
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            check(menu.page == GamePage.SINGLE_PLAYER)
            tap(400, 80)
            tap(135, 145)
            check(commands.single() == GameCommand.StartSinglePlayer(gameMaps.first().id, 0)) { commands }
            menu.snapshot(mobile.snapshot().copy(phase = GamePhase.PLAYING))
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            check(commands.last() == GameCommand.PauseGame)
            menu.snapshot(mobile.snapshot().copy(phase = GamePhase.PAUSED, canResume = true))
            draw()
            check(menu.page == GamePage.PAUSE)
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            check(commands.last() == GameCommand.ResumeGame)
            menu.snapshot(mobile.snapshot())
            draw()
            commands.clear()
            tap(400, 343)
            check(menu.page == GamePage.SETTINGS) { menu.page }
            drag(294, 281, 294, 130)
            tap(45, 112)
            rejectSettings = true
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            check(posted.isNotEmpty()) { "保存回调未交回宿主线程" }
            draw()
            val settings = GameCommand.ApplySettings(mapOf("showUnitWaypoints" to "false"))
            check(commands.single() == settings && menu.page == GamePage.SETTINGS) { commands }
            check("未能保存" in dom.getInnerRml("message").orEmpty())
            rejectSettings = false
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(752, 23)
            check(commands == listOf(settings, settings) && menu.page == GamePage.MAIN_MENU) { commands }
            tap(400, 343)
            drag(294, 281, 440, 281)
            tap(752, 23)
            val volume = (commands.last() as GameCommand.ApplySettings).values
            check(volume.keys == setOf("musicVolume") && volume.getValue("musicVolume").toFloat() in 0.7f..0.9f) { volume }
            tap(400, 270)
            check(menu.page == GamePage.MULTIPLAYER)
            tap(400, 130)
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(400, 270)
            val before = commands.size
            checkNotNull(inputResult)("late.example")
            draw()
            check(commands.size == before) { "重新打开同一页面后执行了旧输入 $commands" }
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(400, 395)
            check(drawn.any { it.endsWith("help1.png") })
            tap(400, 300)
            check(drawn.any { it.endsWith("help2.png") })
            tap(20, 20)
            check(menu.page == GamePage.MAIN_MENU)
            RmlNative.resize(handle, 1280, 720, 2f)
            draw()
            tap(640, 225)
            check(menu.page == GamePage.SINGLE_PLAYER) { "紧凑横屏主菜单不可点击" }
            check(errors.isEmpty()) { errors }
            println("PASS: Android RmlUi touch, map grid, drag, back, pause, settings retry, help and compact landscape")
        } finally { RmlNative.destroy(handle) }
    }
}
