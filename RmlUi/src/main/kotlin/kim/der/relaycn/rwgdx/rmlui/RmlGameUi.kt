package kim.der.relaycn.rwgdx.rmlui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.graphics.GameFonts

/** Rml 文档只承载展示；所有业务阶段由 GameSnapshot 驱动，不执行文档脚本。 */
class RmlGameUi : GameUi {
    private enum class Page(val title: String) {
        HOME("铁锈战争"), SINGLE("单人游戏"), HOST("创建房间"), JOIN("加入服务器"),
        ROOM("房间"), MAPS("选择地图"), SETTINGS("设置"), PAUSE("游戏已暂停"),
        CONNECTING("正在连接"), CLOSED("连接已关闭")
    }
    private lateinit var client: GameClient
    private lateinit var host: UiHost
    private var renderer: RmlRenderer? = null
    private var native = 0L
    private var font = byteArrayOf()
    private var state = GameSnapshot()
    private var page = Page.HOME
    private var mapReturn = Page.SINGLE
    private var settingsReturn = Page.HOME
    private var width = 1
    private var height = 1
    private var dirty = true
    private var resetInput = false
    private var closed = false
    private var suspended = false
    private var pending = false
    private var generation = 0L
    private var documentGeneration = 0L
    private var buttonSequence = 0
    private val pressedButtons = mutableSetOf<Int>()
    private var status = ""
    private var failed = false
    private var name = "Player"
    private var address = ""
    private var password = ""
    private var publicRoom = false
    private var useMods = true
    private var singleMap = ""
    private var difficulty = 0
    private var options = RoomOptions()
    private var chat = ""
    private var teamChat = false
    private val messages = ArrayDeque<String>()
    private val settingEdits = linkedMapOf<String, String>()
    private val actions = linkedMapOf<String, () -> Unit>()
    private val lobby get() = state.room?.takeIf { state.phase == GamePhase.ROOM }
    private val canStartRoom get() = lobby?.let { it.canStart && (!it.localIsHost || options == it.options) } == true
    private val canReturnToRoom get() = state.phase == GamePhase.PAUSED && state.room?.localIsHost == true

    override fun attach(client: GameClient, host: UiHost) {
        check(renderer == null && !closed) { "RmlUi is already attached or closed" }
        this.client = client; this.host = host
        state = client.snapshot(); name = state.playerName
        page = phasePage(state.phase); options = state.room?.options ?: RoomOptions()
        width = host.width.coerceAtLeast(1); height = host.height.coerceAtLeast(1)
        val file = GameFonts.resolve()
        font = file.readBytes()
        check(font.isNotEmpty()) { "RmlUi font is empty: ${file.path()}" }
        createContext()
    }

    private fun createContext() {
        val target = RmlRenderer { id ->
            val callback = actions[id]
            if (callback == null) Gdx.app.error("RmlUi", "Unknown or stale action '$id'") else callback()
        }
        renderer = target
        target.resize(width, height)
        native = RmlNative.create(target, font, width, height, host.density.coerceIn(1f, 3f))
        check(native != 0L) { "RmlUi context creation returned null" }
        dirty = true
        Gdx.app.log("RmlUi", "Context created: ${width}x$height, density=${host.density}, font=${font.size} bytes")
    }

    private fun phasePage(phase: GamePhase) = when (phase) {
        GamePhase.MENU -> Page.HOME
        GamePhase.CONNECTING -> Page.CONNECTING
        GamePhase.ROOM -> Page.ROOM
        GamePhase.PAUSED, GamePhase.PLAYING -> Page.PAUSE
        GamePhase.CLOSED -> Page.CLOSED
    }

    override fun onSnapshot(snapshot: GameSnapshot) {
        if (closed || snapshot == state) return
        val previous = state
        state = snapshot
        if (snapshot.phase != previous.phase) { open(phasePage(snapshot.phase)); status = ""; failed = false }
        if (snapshot.room?.options != previous.room?.options || snapshot.room?.localIsHost != previous.room?.localIsHost) {
            options = snapshot.room?.options ?: RoomOptions()
        }
        dirty = true
    }

    override fun onEvent(event: GameEvent) {
        if (closed) return
        when (event) {
            is GameEvent.Chat -> {
                messages.addLast("${if (event.teamOnly) "[队伍] " else ""}${event.playerName}：${event.message}")
                while (messages.size > 40) messages.removeFirst()
            }
            is GameEvent.Error -> notice(event.message, true)
            is GameEvent.Notice -> notice("${event.title}：${event.message}")
            is GameEvent.Loading -> notice(event.message + (event.progress?.let { " ${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: ""))
        }
        dirty = true
    }

    override fun resize(width: Int, height: Int) {
        if (closed || width <= 0 || height <= 0) return
        this.width = width; this.height = height
        renderer?.resize(width, height)
        if (native != 0L) RmlNative.resize(native, width, height, host.density.coerceIn(1f, 3f))
    }

    override fun render(deltaSeconds: Float) {
        if (closed || suspended || state.phase == GamePhase.PLAYING || native == 0L) return
        rebuildIfDirty()
        val target = renderer ?: return
        target.begin()
        try { RmlNative.render(native) } finally { target.end() }
    }

    private fun open(next: Page) {
        // 点击回调仍在 JNI 栈内，原生输入状态留到下一次装入文档时清理。
        pressedButtons.clear()
        resetInput = true
        page = next
        dirty = true
    }
    private fun notice(text: String, error: Boolean = false) { status = text; failed = error; dirty = true }

    private fun submit(command: GameCommand, cancel: Boolean = false, success: () -> Unit = {}) {
        if (closed || (pending && !cancel)) return
        pending = true
        val commandGeneration = ++generation
        notice("正在处理，请稍候…")
        try {
            client.submit(command) { result -> host.post(Runnable {
                if (!closed && generation == commandGeneration) {
                    pending = false
                    when (result) {
                        CommandResult.Success -> { success(); notice("操作完成") }
                        is CommandResult.Rejected -> notice(result.message, true)
                    }
                }
            }) }
        } catch (failure: Exception) {
            if (generation == commandGeneration) { pending = false; notice(failure.message ?: "操作失败", true) }
            Gdx.app.error("RmlUi", "Command failed: ${command.javaClass.simpleName}", failure)
        }
    }

    private fun prompt(title: String, value: String, accepted: (String) -> Unit) {
        val origin = page
        host.requestTextInput(title, value) { text -> host.post(Runnable {
            if (!closed && page == origin && text != null) { accepted(text); dirty = true }
        }) }
    }

    private fun StringBuilder.text(value: String) { append("<p>").append(escape(value)).append("</p>") }
    private fun StringBuilder.button(label: String, enabled: Boolean = true, action: () -> Unit) {
        val id = "a${documentGeneration}_${buttonSequence++}"
        val active = enabled && !pending
        if (active) actions[id] = action
        append("<button id=\"").append(id).append('"')
        if (!active) append(" disabled=\"disabled\"")
        append('>').append(escape(label)).append("</button>")
    }
    private fun StringBuilder.command(label: String, command: GameCommand, enabled: Boolean = true) {
        button(label, enabled) { submit(command) }
    }
    private fun StringBuilder.edit(label: String, value: String, accepted: (String) -> Unit) {
        button("$label：$value") { prompt(label, value, accepted) }
    }
    private fun StringBuilder.toggle(label: String, value: Boolean, accepted: (Boolean) -> Unit) {
        button("$label：${if (value) "开" else "关"}") { accepted(!value); dirty = true }
    }
    private fun StringBuilder.integer(label: String, value: Int, minimum: Int, accepted: (Int) -> Unit) {
        edit(label, value.toString()) { raw ->
            val parsed = raw.toIntOrNull()
            if (parsed == null || parsed < minimum) notice("$label 需要不小于 $minimum 的整数", true) else accepted(parsed)
        }
    }

    private fun rebuildIfDirty() {
        // 文档替换会丢弃 RmlUi active 元素，松开事件必须先交给按下时的文档。
        if (!dirty || native == 0L || pressedButtons.isNotEmpty()) return
        actions.clear(); documentGeneration++; buttonSequence = 0
        val body = buildString {
            append("<h1>").append(escape(page.title)).append("</h1>")
            if (status.isNotBlank()) append("<p class=\"").append(if (failed) "error" else "status")
                .append("\">").append(escape(status)).append("</p>")
            when (page) {
                Page.HOME -> {
                    text("指挥你的部队，建设基地，赢得战斗。")
                    button("单人游戏") { open(Page.SINGLE) }
                    button("创建房间") { open(Page.HOST) }
                    button("加入服务器") { open(Page.JOIN) }
                    if (state.canResume) command("继续游戏", GameCommand.ResumeGame)
                    button("设置") { settingsReturn = page; open(Page.SETTINGS) }
                    button("退出") { host.requestExit() }
                }
                Page.SINGLE -> {
                    val selected = state.maps.firstOrNull { it.id == singleMap } ?: state.maps.firstOrNull()
                    singleMap = selected?.id.orEmpty()
                    button("地图：${selected?.title ?: "没有可用地图"}") { mapReturn = page; open(Page.MAPS) }
                    button("AI 难度：$difficulty") { difficulty = if (difficulty >= 3) -2 else difficulty + 1; dirty = true }
                    command("开始游戏", GameCommand.StartSinglePlayer(singleMap, difficulty), singleMap.isNotBlank())
                    button("返回") { open(Page.HOME) }
                }
                Page.HOST, Page.JOIN -> connectionForm()
                Page.ROOM -> roomForm()
                Page.MAPS -> {
                    // Client 通过当前阶段的快照提供候选地图。
                    if (state.maps.isEmpty()) text("没有可用地图")
                    state.maps.forEach { map -> button(map.title) {
                        if (state.maps.none { it.id == map.id }) return@button
                        if (mapReturn == Page.ROOM) {
                            if (lobby?.localIsHost != true) return@button
                            options = options.copy(mapId = map.id)
                        } else singleMap = map.id
                        open(mapReturn)
                    } }
                    button("返回") { open(mapReturn) }
                }
                Page.SETTINGS -> settingsForm()
                Page.PAUSE -> {
                    command("继续游戏", GameCommand.ResumeGame)
                    button("设置") { settingsReturn = page; open(Page.SETTINGS) }
                    if (canReturnToRoom) button("返回房间") {
                        if (canReturnToRoom) submit(GameCommand.ReturnToRoom)
                    }
                    command("离开游戏", GameCommand.LeaveGame())
                }
                Page.CONNECTING -> {
                    text("正在等待服务器响应…")
                    // 连接中的取消操作必须可用，即使另一个异步命令尚未结束。
                    val id = "cancel$documentGeneration"
                    actions[id] = { submit(GameCommand.CancelJoin, cancel = true) }
                    append("<button id=\"$id\">取消连接</button>")
                }
                Page.CLOSED -> button("退出") { host.requestExit() }
            }
        }
        val document = """<rml><head><title>Rusted Warfare</title><style>
            body { display: block; width: 100%; height: 100%; box-sizing: border-box;
              margin: 0; padding: 32dp; background-color: #101923; color: #f3f6fa;
              font-family: Droid Sans Fallback; font-size: 18dp; }
            #panel { display: block; width: 100%; max-width: 760dp; margin: auto; height: 100%; overflow-y: auto; }
            h1 { display: block; font-size: 30dp; margin: 0 0 16dp 0; }
            p { display: block; margin: 0 0 12dp 0; line-height: 1.5; }
            button { display: block; width: 100%; min-height: 48dp; margin: 0 0 8dp 0;
              padding: 12dp; background-color: #264357; border: 1dp #45657c;
              color: #ffffff; text-align: left; tab-index: auto; }
            button:hover, button:focus { background-color: #356080; border-color: #b5e8ff; }
            button:active { background-color: #166546; }
            button:disabled { background-color: #26313c; color: #b7c1cd; }
            .error { color: #ffb5b5; } .status { color: #b5e8ff; }
            </style></head><body><div id="panel">$body</div></body></rml>""".trimIndent()
        RmlNative.loadDocument(native, document, resetInput)
        resetInput = false
        dirty = false
        Gdx.app.log("RmlUi", "Document loaded: ${page.name}, ${actions.size} actions")
    }

    private fun StringBuilder.connectionForm() {
        edit("玩家名称", name) { if (it.isBlank()) notice("请输入玩家名称", true) else name = it.trim() }
        if (page == Page.JOIN) edit("服务器地址", address) { address = it.trim() }
        button("密码：${if (password.isEmpty()) "无" else "********"}") { prompt("密码（留空表示无密码）", password) { password = it } }
        if (page == Page.HOST) {
            toggle("公开房间", publicRoom) { publicRoom = it }
            toggle("使用模组", useMods) { useMods = it }
            command("创建房间", GameCommand.HostRoom(name.trim(), password.takeIf { it.isNotEmpty() }, publicRoom, useMods), name.isNotBlank())
        } else command("加入", GameCommand.JoinServer(address, name.trim(), password.takeIf { it.isNotEmpty() }), address.isNotBlank() && name.isNotBlank())
        button("返回") { open(Page.HOME) }
    }

    private fun StringBuilder.roomForm() {
        val room = state.room ?: run { text("正在读取房间信息…"); return }
        text(when {
            room.localIsHost -> "你是房主"
            room.canStart -> "你拥有房间控制权"
            else -> "等待房主开始游戏"
        })
        room.players.forEach { player ->
            text("${player.name}${if (player.local) "（你）" else ""} · ${if (player.spectator) "观战" else "队伍 ${player.team}"}")
            if (canChangeTeam(player)) {
                val teamAction = when {
                    player.spectator && player.local -> "重新参战"
                    player.spectator -> "让 ${player.name} 重新参战"
                    player.local -> "调整我的队伍"
                    else -> "调整 ${player.name} 的队伍"
                }
                button(teamAction) { promptForTeam(player) }
                if (!player.spectator) {
                    button(if (player.local) "进入观战" else "让 ${player.name} 观战") {
                        if (canChangeTeam(player)) submit(GameCommand.SetPlayerTeam(player.id, player.team, spectator = true))
                    }
                }
            }
            if (canKick(player)) button("移出房间：${player.name}") {
                if (canKick(player)) submit(GameCommand.KickPlayer(player.id))
            }
        }
        if (room.localIsHost) {
            button("地图：${state.maps.firstOrNull { it.id == options.mapId }?.title ?: options.mapId}") {
                if (lobby?.localIsHost == true) { mapReturn = Page.ROOM; open(Page.MAPS) }
            }
            integer("初始资金", options.startingCredits, 0) { options = options.copy(startingCredits = it) }
            edit("收入倍率", options.incomeMultiplier.toString()) {
                val value = it.toFloatOrNull()
                if (value == null || !value.isFinite() || value <= 0) notice("收入倍率必须为正数", true)
                else options = options.copy(incomeMultiplier = value)
            }
            button("战争迷雾：${options.fog}") { options = options.copy(fog = (options.fog + 1) % 3); dirty = true }
            integer("初始单位", options.startingUnits, 1) { options = options.copy(startingUnits = it) }
            button("AI 难度：${options.aiDifficulty}") { options = options.copy(aiDifficulty = if (options.aiDifficulty >= 3) -2 else options.aiDifficulty + 1); dirty = true }
            toggle("禁用核武器", options.noNukes) { options = options.copy(noNukes = it) }
            toggle("共享控制", options.sharedControl) { options = options.copy(sharedControl = it) }
            button("应用房间配置") { applyRoomOptions() }
        } else text("地图：${state.maps.firstOrNull { it.id == room.options.mapId }?.title ?: room.options.mapId}")
        if (room.canStart) button("开始游戏", canStartRoom) {
            if (canStartRoom) submit(GameCommand.StartGame)
        }
        text("聊天")
        messages.forEach { text(it) }
        edit("消息", chat) { chat = it }
        toggle("仅队伍可见", teamChat) { teamChat = it }
        button("发送消息", chat.isNotBlank()) { submit(GameCommand.SendChat(chat.trim(), teamChat)) { chat = "" } }
        command("离开房间", GameCommand.LeaveGame())
    }

    // 代理房主的控制权通过开局权限体现。成员可以向服务器申请调整自己。
    private fun canChangeTeam(player: PlayerSnapshot) =
        lobby?.let { player in it.players && (player.local || it.localIsHost || it.canStart) } == true

    private fun canKick(player: PlayerSnapshot) =
        !player.local && lobby?.let { it.localIsHost && player in it.players } == true

    private fun promptForTeam(player: PlayerSnapshot) {
        if (!canChangeTeam(player)) return
        prompt("队伍编号（从 0 开始）", player.team.coerceAtLeast(0).toString()) { raw ->
            if (!canChangeTeam(player)) return@prompt
            val team = raw.trim().toIntOrNull()
            if (team == null || team < 0) notice("请输入不小于 0 的队伍编号", true)
            else submit(GameCommand.SetPlayerTeam(player.id, team))
        }
    }

    private fun applyRoomOptions() {
        if (lobby?.localIsHost != true) return
        val submitted = options
        submit(GameCommand.ConfigureRoom(submitted)) {
            // 重选同一张图时服务端配置可能保持相等，仍需以已确认的快照同步草稿。
            if (options == submitted) {
                client.snapshot().room?.takeIf { it.localIsHost }?.let { options = it.options }
            }
        }
    }

    private fun StringBuilder.settingsForm() {
        if (state.settings.isEmpty()) text("没有可用设置")
        state.settings.forEach { setting ->
            val value = settingEdits[setting.id] ?: setting.value
            when (setting.kind) {
                SettingKind.BOOLEAN -> toggle(setting.title, value.equals("true", true)) { settingEdits[setting.id] = it.toString() }
                SettingKind.CHOICE -> button("${setting.title}：$value", setting.choices.isNotEmpty()) {
                    settingEdits[setting.id] = setting.choices[(setting.choices.indexOf(value) + 1) % setting.choices.size]; dirty = true
                }
                else -> edit(setting.title, value) {
                    if (setting.kind == SettingKind.NUMBER && it.toDoubleOrNull()?.isFinite() != true) notice("${setting.title} 需要有效数字", true)
                    else settingEdits[setting.id] = it
                }
            }
        }
        button("保存设置", settingEdits.isNotEmpty()) { submit(GameCommand.ApplySettings(settingEdits.toMap())) { settingEdits.clear() } }
        button("返回") { open(settingsReturn) }
    }

    override fun input(event: UiInput): Boolean {
        if (closed || suspended || native == 0L) return false
        val key = when (event) { is UiInput.KeyDown -> event.keyCode; is UiInput.KeyUp -> event.keyCode; else -> -1 }
        val back = key == Input.Keys.ESCAPE || key == Input.Keys.BACK
        // 对局阶段完全让出画面和游戏输入，只保留暂停快捷键。
        if (state.phase == GamePhase.PLAYING) {
            if (back && event is UiInput.KeyDown) submit(GameCommand.PauseGame)
            return back
        }
        if (back) {
            if (event is UiInput.KeyDown) when (page) {
                Page.PAUSE -> submit(GameCommand.ResumeGame)
                Page.CONNECTING -> submit(GameCommand.CancelJoin, cancel = true)
                Page.MAPS -> open(mapReturn)
                Page.SETTINGS -> open(settingsReturn)
                Page.SINGLE, Page.HOST, Page.JOIN -> open(Page.HOME)
                else -> Unit
            }
            return true
        }
        rebuildIfDirty()
        when (event) {
            is UiInput.KeyDown -> RmlNative.key(native, event.keyCode, true)
            is UiInput.KeyUp -> RmlNative.key(native, event.keyCode, false)
            is UiInput.Character -> RmlNative.text(native, event.value.toString())
            is UiInput.PointerMove -> RmlNative.pointerMove(native, event.x, event.y)
            is UiInput.PointerDrag -> if (event.pointer == 0) RmlNative.pointerMove(native, event.x, event.y)
            is UiInput.PointerDown -> if (event.pointer == 0) {
                pressedButtons.add(event.button)
                RmlNative.pointerMove(native, event.x, event.y); RmlNative.pointerButton(native, event.button, true)
            }
            is UiInput.PointerUp -> if (event.pointer == 0 && pressedButtons.remove(event.button)) {
                RmlNative.pointerMove(native, event.x, event.y)
                RmlNative.pointerButton(native, event.button, false)
            }
            is UiInput.Scroll -> RmlNative.scroll(native, event.x, event.y)
        }
        return true
    }

    override fun pause() { suspended = true }
    override fun resume() {
        if (closed || !suspended) return
        // Surface 可能重建；销毁旧文档并重建 Context，纹理/Mesh 使用 libGDX managed 资源。
        destroyContext()
        createContext()
        suspended = false
    }
    private fun destroyContext() {
        pressedButtons.clear()
        val old = native; native = 0L
        try { if (old != 0L) RmlNative.destroy(old) } finally { renderer?.close(); renderer = null; actions.clear() }
    }
    override fun close() {
        if (closed) return
        closed = true; generation++
        destroyContext(); font = byteArrayOf()
    }

    private fun escape(value: String): String = buildString(value.length) {
        value.forEach { append(when (it) { '&' -> "&amp;"; '<' -> "&lt;"; '>' -> "&gt;"; '"' -> "&quot;"; '\'' -> "&#39;"; else -> it.toString() }) }
    }
}
