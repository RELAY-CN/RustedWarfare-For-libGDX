package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.host.InGameMenu
import kim.der.relaycn.rwgdx.host.ServerDirectory
import kim.der.relaycn.rwgdx.ui.OriginalKeyBindings
import kim.der.relaycn.rwgdx.ui.OriginalMultiplayer
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.rmlui.RmlCallbacks
import kim.der.relaycn.rwgdx.rmlui.RmlNative
import java.io.File
import java.util.Properties
import javax.imageio.ImageIO

/** 用实际 JNI 的文档、表单和事件分发运行原版页面，不要求测试机具备 GL 窗口。 */
object OriginalNativeCheck {
    private fun verifyRocketFonts(root: File, callbacks: RmlCallbacks) {
        val textures = mutableSetOf<Long>()
        val probe = object : RmlCallbacks by callbacks {
            override fun readFile(path: String) = """
                <rml><head><style>
                body { width: 100%; height: 100%; font-family: Droid Sans Fallback; font-size: 16px; }
                div { display: block; }
                </style></head><body><div id="message"/></body></rml>
            """.trimIndent().toByteArray()

            override fun generateTexture(rgba: ByteArray, width: Int, height: Int): Long =
                callbacks.generateTexture(rgba, width, height).also { check(textures.add(it)) }

            override fun releaseTexture(handle: Long) {
                check(textures.remove(handle))
                callbacks.releaseTexture(handle)
            }
        }
        val font = File(root, "font/DroidSansFallback.ttf").readBytes()
        // 交替使用新汉字，旧字符集的图集最多保留到下一次布局。第二轮还会复用同一进程的字体注册表。
        repeat(2) {
            val handle = RmlNative.create(probe, font, 640, 480, 0.75f)
            try {
                RmlNative.loadDocumentPath(handle, "rw-mobile/menu.rml")
                repeat(40) { index ->
                    RmlNative.setInnerRml(handle, "message", "<div>联机玩家${'一' + index}</div>")
                    RmlNative.render(handle)
                    RmlNative.render(handle)
                    check(textures.size in 1..2) { "第 ${index + 1} 条消息后有 ${textures.size} 张字形图集" }
                }
            } finally {
                RmlNative.destroy(handle)
            }
            check(textures.isEmpty()) { "文档关闭后仍持有字形纹理" }
        }
    }

    private fun verifyInGameMenu(host: UiHost) {
        val commands = mutableListOf<GameCommand>()
        val messages = mutableListOf<String>()
        val exports = mutableListOf<String>()
        val saves = mutableListOf<GameContentRequest>()
        val posted = ArrayDeque<Runnable>()
        var state = GameSnapshot(phase = GamePhase.PLAYING)
        var canReturn = false
        var reinvites = 0
        lateinit var decide: (InGameMenu.Decision?) -> Unit
        lateinit var input: (String?) -> Unit
        val client = object : GameClient, GameContent {
            override fun snapshot() = state
            override fun subscribe(listener: GameListener) = Subscription {}
            override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
                commands += command
                completion(CommandResult.Success)
            }
            override fun content() = GameContentSnapshot()
            override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) {
                saves += request
                completion(if (saves.size == 1) GameContentResult.Success else GameContentResult.Rejected("同名存档已存在"))
            }
        }
        val menuHost = object : UiHost by host {
            override fun post(action: Runnable) { posted += action }
            override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) {
                input = completed
            }
        }
        val menu = InGameMenu(client, menuHost, messages::add, { _, room, answer ->
            canReturn = room
            decide = answer
        }, exports::add) { reinvites++ }
        check(!menu.select(11))
        check(menu.select(15) && !canReturn)
        decide(null)
        decide(InGameMenu.Decision.ACCEPT)
        check(commands.isEmpty())
        menu.select(15)
        decide(InGameMenu.Decision.ACCEPT)
        check(commands.single() == GameCommand.LeaveGame())
        menu.select(12)
        input(" 测试存档 ")
        input("不应重复保存")
        check(saves.single() == GameContentRequest.SaveGame("测试存档") && messages.isEmpty())
        posted.removeFirst().run()
        check(messages.single() == "游戏已保存")
        menu.select(12)
        input("测试存档")
        posted.removeFirst().run()
        check(messages.last() == "同名存档已存在")
        menu.select(18)
        input("../越界")
        check(exports.isEmpty() && messages.last().contains("无效字符"))
        menu.select(18)
        input("新地图.tmx")
        check(exports.single() == "新地图")
        val room = RoomSnapshot(false, RoomOptions(), listOf(PlayerSnapshot(0, "玩家甲", 0, true, false)), false)
        state = state.copy(room = room)
        commands.clear()
        menu.select(10)
        check(!canReturn)
        decide(InGameMenu.Decision.RETURN_TO_ROOM)
        menu.select(21)
        check(commands.isEmpty())
        menu.select(14)
        check("玩家甲" in messages.last())
        menu.select(13)
        input("全体")
        menu.select(16)
        input("队伍")
        menu.select(19)
        decide(InGameMenu.Decision.ACCEPT)
        check(commands == listOf(GameCommand.SendChat("全体"), GameCommand.SendChat("队伍", true), GameCommand.SendChat("-surrender")))
        state = state.copy(room = room.copy(localIsHost = true))
        menu.select(10)
        check(canReturn)
        decide(InGameMenu.Decision.RETURN_TO_ROOM)
        check(commands.last() == GameCommand.ReturnToRoom)
        commands.clear()
        menu.select(10)
        menu.invalidate()
        decide(InGameMenu.Decision.ACCEPT)
        menu.select(13)
        menu.invalidate()
        input("上一局")
        check(commands.isEmpty())
        menu.select(2)
        check(commands.single() == GameCommand.PauseGame)
        menu.select(17)
        check(reinvites == 1)
        state = state.copy(phase = GamePhase.PAUSED, room = room)
        menu.select(13)
        check(commands.size == 1)
        menu.select(21)
        check(commands.size == 1 && messages.last() == "仅房主可结束联网对局")
        state = state.copy(room = room.copy(localIsHost = true))
        menu.select(21)
        check(commands.last() == GameCommand.ReturnToRoom)
        commands.clear()
        menu.select(20)
        check(commands.single() == GameCommand.LeaveGame())
    }

    @JvmStatic fun main(args: Array<String>) {
        val root = File(args.first())
        val libRocket = args.getOrNull(1) == "--librocket"
        if (!libRocket) {
            OriginalFontCheck.verify(root)
        }
        val translations = Properties()
        for (locale in listOf("", "_zh_cn")) {
            File(root, "assets/translations/Strings$locale.properties").reader().use { translations.load(it) }
        }
        val maps = File(root, "assets/maps/normal").listFiles()!!.filter { it.extension == "tmx" }.sorted()
        val sandbox = "maps/skirmish/[p2]Big Island (2p).tmx"
        var room: RoomSnapshot? = null
        var connecting = false
        var sandboxDefaults = SkirmishOptions()
        var directory = false
        var refreshResult: ((GameContentResult) -> Unit)? = null
        val listing = ServerDirectory()
        val server = listing.server("local", "<b>测试</b>", "localhost", 5123, 123, "Big Island & 海岛", 1, 4, true, "1.15")
        check(server.address == "localhost:5123" && listing.lookup(server.address) == null)
        val invalid = listing.server("bad", null, "0.0.0.0", 5123, 0, null, 0, 0, false, null)
        check(invalid.unavailableReason != null)
        val hidden = listing.server("hidden", null, "0.0.0.0", 5123, 234, null, 0, 4, false, null)
        val lookup = checkNotNull(listing.lookup(hidden.address))
        check(lookup.id == "hidden" && lookup.queryId == 234)
        val deadline = System.nanoTime() + 1_000_000_000L
        check(lookup.resolve(deadline) { it(Result.success("127.0.0.1:5123")) } == "127.0.0.1:5123")
        check(runCatching { lookup.resolve(deadline) { it(Result.success("get|bad:5123")) } }.isFailure)
        check(runCatching { listing.lookup("get|bad") }.isFailure)
        val commands = mutableListOf<GameCommand>()
        val requests = mutableListOf<GameContentRequest>()
        val uiSetting = GameSetting("rwgdx.host.ui", "UI 框架", "rmlui", SettingKind.CHOICE, listOf("material", "rmlui"))
        val client = object : GameClient, GameContent {
            override fun snapshot() = GameSnapshot(phase = when {
                connecting -> GamePhase.CONNECTING
                room != null -> GamePhase.ROOM
                else -> GamePhase.MENU
            },
                room = room, maps = listOf(GameMap(sandbox, "Big Island")), settings = listOf(
                GameSetting("showUnitWaypoints", "Waypoints", "true", SettingKind.BOOLEAN),
                GameSetting("showHp", "Health", "false", SettingKind.BOOLEAN), uiSetting))
            override fun subscribe(listener: GameListener) = Subscription {}
            override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
                commands += command
                completion(CommandResult.Success)
            }
            override fun content() = GameContentSnapshot(
                capabilities = setOf(GameContentCapability.SCENARIOS, GameContentCapability.MODS,
                    GameContentCapability.KEY_BINDINGS, GameContentCapability.CHANGE_KEY_BINDINGS) +
                    if (directory) setOf(GameContentCapability.SERVER_DIRECTORY) else emptySet(),
                sandboxDefaults = sandboxDefaults,
                servers = if (directory) listOf(server, invalid, hidden) else emptyList(),
                keyBindings = listOf(GameContentSnapshot.KeyBinding("up", "Move & pan", listOf(GameContentSnapshot.KeyStroke("W"), null))),
                scenarios = maps.map { GameContentSnapshot.Scenario(it.name, it.nameWithoutExtension,
                    GameContentSnapshot.ScenarioKind.CAMPAIGN, "maps/normal/${it.name}") } +
                    GameContentSnapshot.Scenario("editor", "Big Island", GameContentSnapshot.ScenarioKind.SANDBOX, sandbox) +
                    GameContentSnapshot.Scenario("play", "Big Island", GameContentSnapshot.ScenarioKind.SKIRMISH, sandbox),
                mods = listOf(GameContentSnapshot.Mod("m", "模组 A", true, true)))
            override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) {
                requests += request
                if (request == GameContentRequest.RefreshServers) refreshResult = completion
                else completion(GameContentResult.Success)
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
        verifyInGameMenu(host)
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
        lateinit var multiplayer: OriginalMultiplayer
        interpreter = OriginalGameScripts(client, dom, { name, params ->
            when (name) {
                "isDesktop" -> true
                "isIOS", "isMobile", "isLinux", "isMac", "isVersionBeta" -> false
                "getVersionName" -> "1.15"
                "i" -> checkNotNull(translations.getProperty(params.first() as String))
                "fullVersionOnlyStyle" -> ""
                "onShowNewScreen", "setPageMinWidthAndHeight" -> null
                "showKeyBinding" -> bindings.show()
                "selectKey" -> bindings.select(params)
                "open", "delayedOpenNoHistory" -> {
                    val path = params.first() as String
                    bindings.reset()
                    dom.openDocument(path)
                    multiplayer.loaded("gui/$path")
                    interpreter.documentLoaded(path)
                }
                else -> multiplayer.invoke(name, params)
            }
        }, { error(it) })
        val callbacks = object : RmlCallbacks {
            var id = 1L
            override fun readFile(path: String): ByteArray {
                val name = originalResourcePath(path)
                val bytes = File(root, originalInternalPath(name, true)).readBytes()
                if (!name.endsWith(".rml") && !name.endsWith(".rcss")) return bytes
                val source = bytes.toString(Charsets.UTF_8)
                return (if (name.endsWith(".rcss")) originalStyle(source) else originalDocument(source, client) {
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
        multiplayer = OriginalMultiplayer(client, dom, { callbacks.readFile("gui/$it").toString(Charsets.UTF_8) }) { commands += it }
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
        if (!libRocket) {
            handle = RmlNative.create(callbacks, File(root, "font/DroidSansFallback.ttf").readBytes(), host.width, host.height, host.density)
            try {
                loadOriginalFonts(handle)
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
                check(dom.getAttribute(uiSetting.id, "value") == "rmlui")
                dom.setAttribute(uiSetting.id, "value", "material")
                check(boxes.keys == setOf(60, 90)) { "缺少复选框图像 $boxes" }
                val (x, y) = boxes.getValue(90)
                RmlNative.pointerMove(handle, x, y)
                RmlNative.pointerButton(handle, 0, true)
                RmlNative.pointerButton(handle, 0, false)
                interpreter.execute("saveSettings()")
                check(commands.single() == GameCommand.ApplySettings(mapOf("showUnitWaypoints" to "false", "showHp" to "false",
                    uiSetting.id to "material"))) { "$boxes $commands" }
                open("settingsKeyBinding")
                check(dom.getInnerRml("key-0-0") == "W")
                val select = checkNotNull(dom.getAttribute("key-0-0", "onclick"))
                interpreter.execute(select)
                check(bindings.keyDown(Input.Keys.ESCAPE) && requests.isEmpty())
                check(dom.getInnerRml("key-0-0") == "W")
                interpreter.execute(select)
                check(bindings.keyDown(Input.Keys.FORWARD_DEL))
                check(requests.single() == GameContentRequest.BindKey("up", 0, null))
                open("sandboxOptions", sandbox)
                check(interpreter.evaluate("mode") == sandbox) { "打开沙盒时不应自动切到选图页" }
                interpreter.execute("showSandboxMapSelect()")
                while (events.isNotEmpty()) interpreter.execute(events.removeFirst())
                check("sandboxOptions.rml" in dom.getInnerRml("mapHolder").orEmpty())
                open("sandboxOptions", sandbox)
                interpreter.execute("loadConfigAndStartNewSandbox(mode)")
                check(requests.last() == GameContentRequest.StartScenario("editor", 0, SkirmishOptions())) { requests.last() }
                dom.setAttribute("numberOfAIs", "value", "0")
                interpreter.execute("loadConfigAndStartNewSandbox(mode)")
                check(requests.last() == GameContentRequest.StartScenario("editor", 0, SkirmishOptions(0))) { requests.last() }
                sandboxDefaults = SkirmishOptions(9, 4)
                open("sandboxOptions", sandbox)
                interpreter.execute("loadConfigAndStartNewSandbox(mode)")
                check(requests.last() == GameContentRequest.StartScenario("editor", 0, sandboxDefaults)) { requests.last() }
                dom.setAttribute("aiTeams", "value", "5")
                interpreter.execute("loadConfigAndStartNewSandbox(mode)")
                check(requests.last() == GameContentRequest.StartScenario("editor", 0, SkirmishOptions(9, 0, false))) { requests.last() }
                sandboxDefaults = SkirmishOptions()
                open("levelOptions", sandbox)
                check(dom.getAttribute("numberOfAIs", "disabled") == null && dom.getAttribute("aiTeams", "disabled") == null)
                dom.setAttribute("numberOfAIs", "value", "6")
                dom.setAttribute("aiTeams", "value", "3")
                interpreter.execute("loadConfigAndStartNew(mode)")
                check(requests.last() == GameContentRequest.StartScenario("play", 0, SkirmishOptions(6, 2))) { requests.last() }
                open("multiplayerLobby")
                check(dom.getAttribute("refreshButton", "disabled") != null)
                directory = true
                open("multiplayerLobby")
                val refresh = checkNotNull(dom.getAttribute("refreshButton", "onclick"))
                interpreter.execute(refresh)
                check(requests.count { it == GameContentRequest.RefreshServers } == 1)
                val oldRefresh = checkNotNull(refreshResult)
                open("mainMenu")
                oldRefresh(GameContentResult.Success)
                multiplayer.update()
                open("multiplayerLobby")
                checkNotNull(refreshResult)(GameContentResult.Rejected("目录<离线>"))
                multiplayer.update()
                check("离线" in dom.getInnerRml("serverListData").orEmpty())
                interpreter.execute(refresh)
                multiplayer.message("服务器断开连接<b>测试</b>", failure = true)
                checkNotNull(refreshResult)(GameContentResult.Success)
                multiplayer.update()
                val notice = dom.getInnerRml("lobbyMessage").orEmpty()
                check("服务器断开连接" in notice && "<b>" !in notice) { "目录刷新覆盖了断线提示或解析了外部标记：$notice" }
                val rows = checkNotNull(dom.getInnerRml("serverListData"))
                check("mp.server(0)" in rows && "mp.server(1)" !in rows && "<b>" !in rows && "1/4" in rows) { rows }
                dom.setAttribute("username", "value", " Desktop ")
                interpreter.execute("mp.server(2)")
                check(commands.last() == GameCommand.JoinServer(hidden.address, "Desktop"))
                interpreter.execute("mp.server(0)")
                check(server.address == dom.getAttribute("joinAddress", "value"))
                dom.setAttribute("joinPassword", "value", "discard")
                check(multiplayer.key(true))
                interpreter.execute("directJoinPopup()")
                check(dom.getAttribute("joinPassword", "value").isNullOrEmpty())
                dom.setAttribute("joinAddress", "value", "localhost:5123")
                dom.setAttribute("joinPassword", "value", "test")
                interpreter.execute("joinServer(getValueById('joinAddress'))")
                check(commands.last() == GameCommand.JoinServer("localhost:5123", "Desktop", "test"))
                connecting = true
                check(multiplayer.onSnapshot("gui/multiplayerLobby.rml", GamePhase.MENU, GamePhase.CONNECTING) == null)
                check("cancelJoin()" in dom.getInnerRml("mpDialog").orEmpty())
                check(multiplayer.key(true) && commands.last() == GameCommand.CancelJoin)
                connecting = false
                check(multiplayer.onSnapshot("gui/multiplayerLobby.rml", GamePhase.CONNECTING, GamePhase.MENU) == null)
                check(dom.getAttribute("joinAddress", "value") == "localhost:5123")
                check(dom.getAttribute("joinPassword", "value").isNullOrEmpty())
                check(multiplayer.key(false) && commands.last() == GameCommand.JoinServer("localhost:5123", "Desktop"))
                multiplayer.onEvent(GamePhase.CONNECTING, GameEvent.Error("连接失败"))
                multiplayer.onSnapshot("gui/multiplayerLobby.rml", GamePhase.CONNECTING, GamePhase.MENU)
                check("连接失败" in dom.getInnerRml("mpError").orEmpty())
                check(dom.getAttribute("joinAddress", "value") == "localhost:5123")
                interpreter.execute("closePopup(); createAndShowPopup('multiplayerLobby_hostgame.rml', null, 'Host game')")
                dom.setAttribute("password", "value", "test")
                interpreter.execute(checkNotNull(dom.getAttribute("button_private", "onclick")))
                check(commands.last() == GameCommand.HostRoom("Desktop", "test", false, false))
                room = RoomSnapshot(true, RoomOptions(sandbox, startingCredits = 4, noNukes = true),
                    listOf(PlayerSnapshot(1, "<b>Test</b>", 1, true, false)), true)
                check(multiplayer.onSnapshot("gui/multiplayerLobby.rml", GamePhase.MENU, GamePhase.ROOM) == "battleroom.rml")
                open("battleroom")
                check("mp.multiplayerStart" in dom.getInnerRml("roomActions").orEmpty())
                check("<b>" !in dom.getInnerRml("tableListData").orEmpty())
                interpreter.execute("mp.gameOptionsGet()")
                RmlNative.render(handle)
                check(dom.getAttribute("startingCredits", "value") == "4")
                dom.setAttribute("fogMode", "value", "1")
                interpreter.execute(checkNotNull(dom.getAttribute("button_apply", "onclick")))
                check(commands.last() == GameCommand.ConfigureRoom(room.options.copy(fog = 1))) { commands.last() }
                val previous = room
                room = room.copy(options = room.options.copy(startingUnits = 101, incomeMultiplier = 1.25f))
                interpreter.execute("mp.gameOptionsGet()")
                RmlNative.render(handle)
                interpreter.execute(checkNotNull(dom.getAttribute("button_apply", "onclick")))
                check(commands.last() == GameCommand.ConfigureRoom(room.options)) { "不能覆盖已有自定义规则 ${commands.last()}" }
                room = previous
                interpreter.execute("mp.showPlayerConfigForSelf()")
                dom.setAttribute("playerTeam", "value", "-3")
                interpreter.execute("mp.team(1)")
                check(commands.last() == GameCommand.SetPlayerTeam(1, -3, true))
                dom.setAttribute("chatMessageInline", "value", "Ready")
                multiplayer.onEvent(GamePhase.ROOM, GameEvent.Chat(1, "访客", "<button onclick='exit()'>中文首句</button>"))
                val chat = dom.getInnerRml("chatLogHistory").orEmpty()
                check("访客" in chat && "中文首句" in chat && "<button" !in chat)
                check(multiplayer.key(false) && commands.last() == GameCommand.SendChat("Ready"))
                interpreter.execute("mp.showMapSelect(); mp.map(0); mp.multiplayerStart()")
                check(commands.takeLast(2) == listOf(GameCommand.ConfigureRoom(room.options), GameCommand.StartGame))
                room = room.copy(localIsHost = false, canStart = false)
                check(multiplayer.onSnapshot("gui/battleroom.rml", GamePhase.ROOM, GamePhase.ROOM) == null)
                check("mp.multiplayerStart" !in dom.getInnerRml("roomActions").orEmpty())
                val beforeLeave = commands.size
                check(multiplayer.key(true) && commands.size == beforeLeave)
                check("mp.disconnect()" in dom.getInnerRml("mpDialog").orEmpty())
                check(multiplayer.key(true) && commands.size == beforeLeave)
                check(dom.getInnerRml("mpDialog").isNullOrBlank())
                interpreter.execute("mp.multiplayerBackPrompt(); mp.disconnect()")
                check(commands.size == beforeLeave + 1 && commands.last() == GameCommand.LeaveGame())
                room = null
                check(multiplayer.onSnapshot("gui/battleroom.rml", GamePhase.ROOM, GamePhase.MENU) == "multiplayerLobby.rml")
                check(multiplayer.onSnapshot("gui/battleroom.rml", GamePhase.PLAYING, GamePhase.MENU) == "mainMenu.rml")
                directory = false
                connecting = true
                open("multiplayerLobby")
                check("cancelJoin()" in dom.getInnerRml("mpDialog").orEmpty())
                check(multiplayer.key(true) && commands.last() == GameCommand.CancelJoin)
                connecting = false
                check(errors.isEmpty()) { errors.size }
                println("PASS: original RmlUi documents, ${maps.size} campaign maps, thumbnails, mods, checkbox input, key bindings and lobby")
            } finally { RmlNative.destroy(handle) }
        }

        // 同一 JNI 在独立的移动文档上做命中测试，确保不读取桌面 gui。
        val gameMaps = maps.map { GameMap("maps/normal/${it.name}", it.nameWithoutExtension) }
        var rejectSettings = false
        val mobile = object : GameClient by client, GameContent by client {
            override fun content() = client.content().copy(sandboxDefaults = SkirmishOptions(3, 1))
            override fun snapshot() = client.snapshot().copy(maps = gameMaps + GameMap(sandbox, "Big Island") +
                GameMap("maps/menu_background/test.tmx", "背景不能选中"),
                settings = client.snapshot().settings.map {
                    if (it.id == uiSetting.id) it.copy(value = "ai-agent", choices = listOf("ai-agent", "rmlui", "material")) else it
                } + GameSetting("musicVolume", "音量", "0.5", SettingKind.NUMBER))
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
        var menu = AndroidMenu(mobile, touchHost, translations, libRocket)
        val assets = object : UiAssets {
            override fun image(name: String): ByteArray {
                val file = if (name == "btn_black" || name == "btn_orange") "$name.9.png" else "$name.png"
                return File(root, "res/drawable/$file").readBytes()
            }
        }
        val thumbnailY = mutableMapOf<String, Float>()
        val buttonUvs = mutableMapOf<Triple<String, Float, Float>, MutableSet<Pair<Float, Float>>>()
        var repeatingBackground = false
        val touchCallbacks = object : RmlCallbacks by callbacks {
            override fun readFile(path: String) = menu.readResource(path, assets) { File(root, "assets/$it").readBytes() }
            override fun loadTexture(path: String): LongArray {
                val image = ImageIO.read(readFile(path).inputStream())
                images[callbacks.id] = path
                return longArrayOf(callbacks.id++, image.width.toLong(), image.height.toLong())
            }
            override fun onAction(id: String) = menu.enqueue(id)
            override fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long) {
                callbacks.renderGeometry(handle, x, y, texture)
                val path = images[texture] ?: return
                if (path.endsWith("metal.png")) {
                    val vertices = geometry.getValue(handle)
                    repeatingBackground = vertices.indices.step(8).any { vertices[it + 6] > 1f && vertices[it + 7] > 1f }
                }
                if (path.endsWith("btn_black.png") || path.endsWith("btn_orange.png")) {
                    // RmlUi 一次提交整张九宫格，libRocket 按九块依次提交，按同帧的按钮原点合并。
                    val uv = buttonUvs.getOrPut(Triple(path, x, y)) { mutableSetOf() }
                    val vertices = geometry.getValue(handle)
                    for (index in vertices.indices step 8) {
                        uv += vertices[index + 6] to vertices[index + 7]
                    }
                }
                if (path.endsWith("_map.png")) thumbnailY[path] = y + geometry.getValue(handle)[1]
            }
        }
        fun draw() {
            while (posted.isNotEmpty()) posted.removeFirst().run()
            repeat(2) {
                buttonUvs.clear()
                menu.update()
                RmlNative.render(handle)
                for ((button, uv) in buttonUvs) {
                    check(uv.size == 16 && uv.map { it.first }.distinct().size == 4 &&
                        uv.map { it.second }.distinct().size == 4) { "按钮 $button 缺少九宫格切点 $uv" }
                }
            }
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
            check(drawn.any { it.endsWith("btn_black.png") })
            tap(40, 190)
            check(menu.page == GamePage.MAIN_MENU) { "主菜单按钮的空白边缘触发了点击" }
            drawn.clear()
            menu.input(UiInput.PointerDown(400, 190, 0, 0))
            draw()
            check(drawn.any { it.endsWith("btn_orange.png") } && menu.page == GamePage.MAIN_MENU)
            drawn.clear()
            menu.input(UiInput.PointerUp(-1, -1, 0, 0))
            draw()
            check(drawn.none { it.endsWith("btn_orange.png") } && menu.page == GamePage.MAIN_MENU)
            drag(400, 190, 400, 205)
            check(menu.page == GamePage.MAIN_MENU)
            tap(400, 190)
            check(menu.page == GamePage.SINGLE_PLAYER) { menu.page }
            tap(400, 145)
            check(menu.page == GamePage.SKIRMISH) { menu.page }
            tap(400, 76)
            tap(660, 76)
            tap(400, 145)
            check(commands.single() == GameCommand.StartSinglePlayer(sandbox, 0, SkirmishOptions(5, 1))) { commands }
            commands.clear()
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(400, 330)
            check(menu.page == GamePage.SANDBOX) { menu.page }
            tap(400, 145)
            check(requests.last() == GameContentRequest.StartScenario("editor", 0, SkirmishOptions(3, 1))) { requests.last() }
            repeat(5) { tap(400, 76) }
            tap(400, 145)
            check(requests.last() == GameContentRequest.StartScenario("editor", 0, SkirmishOptions(0))) { requests.last() }
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(400, 80)
            check(menu.page == GamePage.CAMPAIGN)
            val markup = dom.getInnerRml("page").orEmpty()
            check("背景不能选中" !in markup && gameMaps.all { it.title in markup })
            check(thumbnailY.values.count { it in 100f..500f } >= 6) { "选图首屏应至少有两行三列 $thumbnailY" }
            val positions = thumbnailY.toMap()
            drag(135, 270, 135, 145)
            check(positions.any { (name, y) -> thumbnailY.getValue(name) < y - 80f }) { "战役列表拖动后未滚动" }
            check(commands.isEmpty()) { "拖动误触地图 $commands" }
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            check(menu.page == GamePage.SINGLE_PLAYER)
            tap(400, 80)
            tap(135, 145)
            check(commands.single() == GameCommand.StartSinglePlayer(gameMaps.first().id, 0)) { commands }
            menu.snapshot(mobile.snapshot().copy(phase = GamePhase.PLAYING))
            val beforeBack = commands.size
            check(!menu.input(UiInput.KeyDown(Input.Keys.BACK)))
            check(!menu.input(UiInput.KeyDown(Input.Keys.ESCAPE)))
            check(commands.size == beforeBack)
            menu.snapshot(mobile.snapshot().copy(phase = GamePhase.PAUSED, canResume = true))
            draw()
            check(menu.page == GamePage.SETTINGS)
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            check(commands.last() == GameCommand.ResumeGame)
            menu.snapshot(mobile.snapshot())
            draw()
            commands.clear()
            tap(400, 343)
            check(menu.page == GamePage.SETTINGS) { menu.page }
            tap(400, 22)
            check(menu.page == GamePage.SETTINGS) { "标题误触保存，当前页为 ${menu.page}" }
            check(repeatingBackground) { "设置页金属背景应按原尺寸平铺" }
            drag(294, 325, 294, 130)
            tap(300, 212)
            val choices = dom.getInnerRml("settingsChoices").orEmpty()
            check(listOf("ai-agent", "rmlui", "material").all { it in choices }) { choices }
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            check(dom.getInnerRml("settingsChoices").isNullOrBlank() && commands.isEmpty())
            tap(300, 212)
            check("rmlui" in dom.getInnerRml("settingsChoices").orEmpty())
            tap(400, 170)
            check("rmlui" in dom.getInnerRml("page").orEmpty() && dom.getInnerRml("settingsChoices").isNullOrBlank()) { dom.getInnerRml("page").orEmpty() }
            tap(300, 212)
            tap(400, 220)
            check("material" in dom.getInnerRml("page").orEmpty() && dom.getInnerRml("settingsChoices").isNullOrBlank()) { dom.getInnerRml("page").orEmpty() }
            tap(45, 112)
            rejectSettings = true
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            check(posted.isNotEmpty()) { "保存回调未交回宿主线程" }
            draw()
            val settings = GameCommand.ApplySettings(mapOf("showUnitWaypoints" to "false", uiSetting.id to "material"))
            check(commands.single() == settings && menu.page == GamePage.SETTINGS) { commands }
            check("未能保存" in dom.getInnerRml("message").orEmpty())
            rejectSettings = false
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(752, 23)
            check(commands == listOf(settings, settings) && menu.page == GamePage.MAIN_MENU) { commands }
            tap(400, 343)
            drag(294, 325, 440, 325)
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
            check("直接加入" in dom.getInnerRml("page").orEmpty() && "late.example" !in dom.getInnerRml("page").orEmpty())
            tap(400, 185)
            check("创建私有房间" in dom.getInnerRml("page").orEmpty())
            tap(400, 80)
            menu.bind(handle)
            checkNotNull(inputResult)("old")
            draw()
            check("未设置" in dom.getInnerRml("page").orEmpty())
            tap(400, 80)
            checkNotNull(inputResult)("secret")
            draw()
            check("secret" !in dom.getInnerRml("page").orEmpty())
            tap(400, 185)
            check(commands.last() == GameCommand.HostRoom(mobile.snapshot().playerName, "secret"))
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            directory = true
            menu.snapshot(mobile.snapshot())
            draw()
            tap(400, 300)
            check("localhost:5123" in dom.getInnerRml("page").orEmpty()) { dom.getInnerRml("page").orEmpty() }
            tap(400, 185)
            check(commands.last() == GameCommand.JoinServer(server.address, mobile.snapshot().playerName))
            tap(400, 130)
            checkNotNull(inputResult)("secret")
            draw()
            tap(400, 185)
            check(commands.last() == GameCommand.JoinServer(server.address, mobile.snapshot().playerName, "secret"))
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(400, 395)
            check(drawn.any { it.endsWith("help1.png") })
            tap(400, 300)
            check(drawn.any { it.endsWith("help2.png") })
            tap(20, 20)
            check(menu.page == GamePage.MAIN_MENU)
            commands.clear()
            room = RoomSnapshot(true, RoomOptions(sandbox), listOf(PlayerSnapshot(1, "测试", 0, true, false)), true)
            menu.snapshot(mobile.snapshot())
            draw()
            check(menu.page == GamePage.ROOM)
            check("roomMap" in dom.getInnerRml("page").orEmpty())
            tap(400, 254)
            tap(400, 126)
            check("1.5×" in dom.getInnerRml("page").orEmpty()) { dom.getInnerRml("page").orEmpty() }
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            check(commands.isEmpty() && "1.5×" !in dom.getInnerRml("page").orEmpty())
            tap(400, 254)
            tap(400, 126)
            tap(400, 433)
            draw()
            check(commands.single() == GameCommand.ConfigureRoom(room.options.copy(incomeMultiplier = 1.5f))) { commands }
            tap(400, 369)
            tap(400, 183)
            check(commands.last() == GameCommand.SetPlayerTeam(1, 1)) { commands }
            val beforeLeave = commands.size
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            check(commands.size == beforeLeave && "确认离开" in dom.getInnerRml("page").orEmpty())
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            check(commands.size == beforeLeave && "离开房间" in dom.getInnerRml("page").orEmpty())
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            draw()
            tap(400, 185)
            check(commands.last() == GameCommand.LeaveGame()) { "确认离开未命中 $commands" }
            room = null
            menu.snapshot(mobile.snapshot())
            menu.resize(1280, 720, 2f)
            draw()
            tap(640, 225)
            check(menu.page == GamePage.SINGLE_PLAYER) { "紧凑横屏主菜单不可点击" }
            tap(640, 290)
            check(menu.page == GamePage.SKIRMISH) { menu.page }
            repeat(3) { tap(640, 150) }
            tap(1060, 150)
            tap(640, 290)
            check(commands.last() == GameCommand.StartSinglePlayer(sandbox, 0, SkirmishOptions(1, 0, false))) { commands }
            connecting = true
            menu.close()
            menu = AndroidMenu(mobile, touchHost, translations, libRocket)
            menu.bind(handle)
            menu.update()
            check("取消连接" in dom.getInnerRml("page").orEmpty())
            menu.input(UiInput.KeyDown(Input.Keys.BACK))
            check(commands.last() == GameCommand.CancelJoin)
            menu.close()
        } finally { RmlNative.destroy(handle) }
        check(geometry.isEmpty() && images.isEmpty()) { "移动菜单释放后残留了网格或图片" }
        connecting = false
        drawn.clear()
        menu = AndroidMenu(mobile, touchHost, translations, libRocket)
        handle = RmlNative.create(touchCallbacks, File(root, "font/DroidSansFallback.ttf").readBytes(), 800, 600, 1f)
        try {
            menu.bind(handle)
            draw()
            check(drawn.any { it.endsWith("title.png") })
            tap(400, 190)
            check(menu.page == GamePage.SINGLE_PLAYER) { "同一进程重建菜单后无法选择单人模式" }
            menu.close()
        } finally { RmlNative.destroy(handle) }
        if (libRocket) {
            verifyRocketFonts(root, callbacks)
        }
        check(geometry.isEmpty() && images.isEmpty())
        check(errors.isEmpty()) { errors }
        val renderer = if (libRocket) "libRocket" else "RmlUi"
        println("PASS: Android $renderer touch, map grid, drag, back, pause, settings retry, help, resize and reopen")
    }

}
