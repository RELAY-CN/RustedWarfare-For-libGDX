package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwgdx.ui.escapeRml
import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwframework.ui.GamePage.*
import kim.der.relaycn.rwgdx.host.PasswordInput
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.rmlui.RmlNative
import kim.der.relaycn.rwgdx.ui.SkirmishSelection
import kim.der.relaycn.rwgdx.ui.roomCredits
import kim.der.relaycn.rwgdx.ui.roomFog
import kim.der.relaycn.rwgdx.ui.roomUnits
import java.util.Properties
import kotlin.math.abs
import kotlin.math.roundToInt

private val roomIncome = listOf(1f, 1.5f, 2f, 2.5f)

/** 两种原生引擎共用的移动菜单。Surface 重建时保留导航、房间与设置草稿。 */
class AndroidMenu(
    private val client: GameClient,
    private val host: UiHost,
    private val strings: Properties,
    private val libRocket: Boolean = false,
) {
    private val navigation = GameNavigation()
    /** 当前触摸事件所属的页面。 */
    val page get() = navigation.page
    private var state = client.snapshot()
    internal val playing get() = state.phase == GamePhase.PLAYING
    private val content get() = (client as? GameContent)?.content()
    private var native = 0L
    private var width = host.width
    private var height = host.height
    private var density = host.density
    private var pageGeneration = 0L
    private var inputGeneration = 0L
    private val actions = mutableListOf<() -> Unit>()
    private val pending = ArrayDeque<() -> Unit>()
    private var dirty = true
    private var message = ""
    private var help = 0
    private var category = "normal"
    private var difficulty = initialDifficulty()
    private val skirmish = SkirmishSelection()
    private val sandboxSelection by lazy { SkirmishSelection(content?.sandboxDefaults) }
    private var player = state.playerName
    private var address = ""
    private enum class Form { HOST, JOIN }
    private var form: Form? = null
    private var password = ""
    private var useMods = true
    private var queried = false
    private var editingRoom: RoomOptions? = null
    private var editingPlayer: Int? = null
    private var leaving = false
    private val changes = mutableMapOf<String, String>()
    private var saving = false
    private var choiceStart: Int? = null
    private var down: UiInput.PointerDown? = null
    private var pressed = false
    private var scrolling = false
    private var sliding = false
    private var lastY = 0

    init {
        navigation.synchronize(state)
        if (state.phase == GamePhase.PAUSED) navigation.open(SETTINGS)
        if (state.phase == GamePhase.CONNECTING) navigation.open(MULTIPLAYER)
    }

    /** 只从插件读取布局。图片由宿主从 APK 的 drawable 与内置地图目录提供。 */
    fun readResource(source: String, images: UiAssets, asset: (String) -> ByteArray): ByteArray {
        val path = source.removePrefix("rw-mobile/")
        return when {
            path == "menu.rml" || path == "menu.rcss" -> {
                val bytes = checkNotNull(javaClass.getResourceAsStream("/rw-mobile/$path")) { "缺少移动布局 $path" }
                    .use { it.readBytes() }
                if (libRocket && path == "menu.rcss") {
                    rocketStyle(bytes.toString(Charsets.UTF_8), width, height, density).toByteArray()
                } else bytes
            }
            path.startsWith("drawable/") && path.endsWith(".png") ->
                images.image(path.removePrefix("drawable/").removeSuffix(".png"))
            path.startsWith("maps/") && path.endsWith("_map.png") && originalResourcePath(path) == path -> asset(path)
            else -> error("不支持的移动界面资源 $source")
        }
    }

    /** 将当前页面绑定到新上下文，旧输入框的回调与触摸状态同时失效。 */
    fun bind(handle: Long) {
        width = host.width.coerceAtLeast(1)
        height = host.height.coerceAtLeast(1)
        density = host.density
        native = handle
        loadDocument()
    }

    private fun loadDocument() {
        // 旧系统输入框不能改写重建后的页面，保存命令仍按原页面交付结果。
        inputGeneration++
        pressed = false
        pending.clear()
        down = null
        RmlNative.loadDocumentPath(native, "rw-mobile/menu.rml")
        dirty = true
    }

    /** libRocket 在读入样式时将相对单位换算为像素，视口变化后需要重新解析。 */
    fun resize(width: Int, height: Int, density: Float) {
        val changed = width != this.width || height != this.height || density != this.density
        this.width = width
        this.height = height
        this.density = density
        RmlNative.resize(native, width, height, density)
        if (libRocket && changed) {
            loadDocument()
        } else if (changed && help > 0) {
            dirty = true
        }
    }

    /** 跟随房间与对局状态切页，保留失败重试所需的表单。 */
    fun snapshot(next: GameSnapshot) {
        if (next.phase != state.phase) {
            // 入房握手仍属于大厅。连接失败时保留地址和拒绝原因，允许直接重试。
            val joining = page == MULTIPLAYER && (next.phase == GamePhase.CONNECTING ||
                state.phase == GamePhase.CONNECTING && next.phase == GamePhase.MENU)
            navigation.synchronize(next)
            if (next.phase == GamePhase.PAUSED) navigation.open(SETTINGS)
            if (joining) navigation.open(MULTIPLAYER) else {
                pageGeneration++
                form = null
                message = ""
            }
            password = ""
            help = 0
            editingRoom = null
            editingPlayer = null
            leaving = false
            saving = false
            changes.clear()
        }
        // 存档等目录由 GameContent 单独发布，游戏快照可以保持不变。
        if (state != next || page == SAVES || page == REPLAYS || page == MODS || page == MULTIPLAYER) dirty = true
        state = next
    }

    /** 取消尚未投递的页面回调并清除临时密码。 */
    fun close() { pageGeneration++; password = "" }

    /** 显示来自宿主的通知、错误及房间聊天。 */
    fun event(event: GameEvent) {
        when (event) {
            is GameEvent.Error -> show(event.message)
            is GameEvent.Notice -> show(event.title + "  " + event.message)
            is GameEvent.Chat -> show(event.playerName + "  " + event.message)
            is GameEvent.Loading -> Unit
        }
    }

    // 只信任当前页面生成的动作序号。玩家名、地图名等动态内容始终按文本处理。
    private fun action(run: () -> Unit): Int {
        actions.add(run)
        return actions.lastIndex
    }

    /** 仅在 JNI 返回后执行页面动作，避免更新正在分发事件的文档。 */
    fun enqueue(id: String) {
        pending.addLast(actions[id.removePrefix("script:").toInt()])
    }

    /** 处理有效动作，按需重新生成当前页面与消息层。 */
    fun update() {
        // 原生回调栈返回后再修改 DOM，切页时丢弃上页残留的触摸和动作。
        while (pending.isNotEmpty() && !dirty) pending.removeFirst().invoke()
        if (!dirty) return
        cancelTouch()
        pending.clear()
        choiceStart = null
        actions.clear()
        RmlNative.setInnerRml(native, "page", layout())
        RmlNative.setInnerRml(native, "message", if (message.isEmpty()) "" else
            """<div class="message" onclick="${action { show("") }}">${escapeRml(message)}</div>""")
        dirty = false
    }

    private fun show(text: String) { message = text; dirty = true }

    private fun open(target: GamePage) {
        if (target == SINGLE_PLAYER) difficulty = initialDifficulty()
        pageGeneration++
        navigation.open(target)
        show("")
    }

    private fun previous() {
        if (page == SETTINGS && state.phase == GamePhase.PAUSED) return submit(GameCommand.ResumeGame)
        if (!navigation.back()) return host.requestExit()
        pageGeneration++
        show("")
    }

    private fun back() {
        when {
            saving -> return
            choiceStart != null -> closeChoices()
            message.isNotEmpty() -> show("")
            help > 0 -> { help = 0; dirty = true }
            state.phase == GamePhase.CONNECTING -> submit(GameCommand.CancelJoin)
            form != null -> editConnection(null)
            editingRoom != null || editingPlayer != null -> closeRoomOptions()
            page == ROOM -> toggleLeave()
            page == SETTINGS -> saveSettings()
            else -> previous()
        }
    }

    // 命令和系统输入可在其他线程完成。即使用户再次打开同一页面，也不能重放旧结果。
    private fun <T> onPage(action: (T) -> Unit): (T) -> Unit {
        val generation = pageGeneration
        return { result -> host.post(Runnable { if (generation == pageGeneration) action(result) }) }
    }

    private fun prompt(title: String, initial: String, action: (String) -> Unit) {
        val token = ++inputGeneration
        host.requestTextInput(title, initial, onPage { value ->
            if (token == inputGeneration && value != null) action(value)
        })
    }

    private fun submit(command: GameCommand, success: () -> Unit = {}) {
        client.submit(command, onPage { result ->
            if (result is CommandResult.Rejected) show(result.message) else success()
        })
    }

    private fun request(command: GameContentRequest) {
        val service = client as? GameContent ?: return show("当前宿主未提供内容服务")
        service.request(command, onPage { result ->
            if (result is GameContentResult.Rejected) show(result.reason)
            else dirty = true
        })
    }

    private fun text(key: String) = checkNotNull(strings.getProperty("menus.$key")) { "缺少翻译 $key" }
    private fun button(label: String, style: String = "button", click: () -> Unit) =
        """<div><div class="$style" onclick="${action(click)}">${escapeRml(label)}</div></div>"""
    private fun note(label: String) = """<div class="note">${escapeRml(label)}</div>"""

    private fun layout(): String = buildString {
        if (help > 0) {
            // 1.15 的四张帮助图均为 800×480。直接使用图片元素，避免旧引擎忽略行内装饰器。
            val imageWidth = minOf(width, height * 5 / 3)
            val top = (height - imageWidth * 3 / 5) / 2
            append("""<div class="guide" onclick="${action {
                help = (help + 1) % 5
                dirty = true
            }}"><img src="drawable/help$help.png" style="width: ${imageWidth}px; margin-top: ${top}px;"/></div>""")
        } else if (page == MAIN_MENU) {
            append("""<div class="screen scroll"><div class="version">v1.15</div><img class="logo" src="drawable/title.png"/>""")
            append(button(text("front.singlePlayer"), "button primary") { open(SINGLE_PLAYER) })
            append(button(text("front.multiplayer"), "button primary") { open(MULTIPLAYER) })
            append(button(text("front.settings"), "button secondary") { open(SETTINGS) })
            append(button(text("front.help")) { help = 1; dirty = true })
            append(button(text("front.mods")) { open(MODS) })
            append("</div>")
            return@buildString
        } else {
            val maps = page in listOf(CAMPAIGN, SKIRMISH, CHALLENGE, SANDBOX, MAPS)
            val chooseDifficulty = maps && state.room == null
            val background = when (page) {
                SETTINGS -> "metal"
                SINGLE_PLAYER, CAMPAIGN, SKIRMISH, CHALLENGE, SANDBOX, MAPS -> ""
                else -> "sheet"
            }
            val title = when {
                maps -> text("singlePlayer.mapSelect.title")
                form == Form.JOIN -> "直接加入"
                form == Form.HOST -> "创建房间"
                editingRoom != null -> "游戏规则"
                editingPlayer != null -> "更换队伍"
                else -> page.title
            }
            append("""<div class="screen $background"><div class="heading">${escapeRml(title)}</div>""")
            if (chooseDifficulty) {
                fun choice(value: String, change: () -> Unit) {
                    val id = action { change(); dirty = true }
                    append("""<span class="choice" onclick="$id">${escapeRml(value)} ▼</span>""")
                }
                if (page == SKIRMISH || page == SANDBOX) {
                    val selection = if (page == SANDBOX) sandboxSelection else skirmish
                    append("""<div class="choices skirmish">""")
                    choice(difficultyName(difficulty)) { difficulty = nextDifficulty(difficulty) }
                    choice("${selection.options.aiCount} 个 AI", selection::nextCount)
                    choice(selection.teamLabel, selection::nextTeam)
                } else {
                    append("""<div class="choices">""")
                    choice("人机难度　${difficultyName(difficulty)}") { difficulty = nextDifficulty(difficulty) }
                }
                append("</div>")
            }
            if (page == SETTINGS) append("""<div class="save" onclick="${action(::saveSettings)}">保存</div>""")
            append("""<div class="list scroll ${if (chooseDifficulty) "maps" else ""}">""")
            val reason = navigation.unavailableReason(page, state, content)
            when {
                reason != null && !maps -> append(note(reason))
                maps -> appendMaps()
                page == SINGLE_PLAYER -> {
                    fun row(key: String, click: () -> Unit) = append(button(text("singlePlayer.$key"), "row", click))
                    row("campaign") { category = "normal"; open(CAMPAIGN) }
                    row("skirmish") { category = "skirmish"; open(SKIRMISH) }
                    row("challenge") { category = "challenge"; open(CHALLENGE) }
                    row("survival") { category = "survival"; open(CHALLENGE) }
                    row("sandbox") { category = "skirmish"; open(SANDBOX) }
                    row("custom") { show("当前安卓宿主尚未提供外部地图目录") }
                    row("loadSave") { open(SAVES) }
                }
                page == SETTINGS -> appendSettings()
                page == SAVES || page == REPLAYS -> appendFiles()
                page == MULTIPLAYER -> appendLobby()
                page == ROOM -> appendRoom(checkNotNull(state.room))
                page == MODS -> {
                    val mods = content!!.mods
                    if (mods.isEmpty()) append(note("没有安装模组"))
                    mods.forEach { append(note(it.title + if (it.loaded) "　已加载" else "　未加载")) }
                }
                else -> error("没有移动布局 $page")
            }
            append("</div></div>")
        }
        append("""<div class="back" onclick="${action(::back)}"><img src="drawable/back_circle.png"/></div>""")
        if (page == SETTINGS) append("""<div id="settingsChoices"/>""")
    }

    private fun StringBuilder.appendMaps() {
        val room = state.room
        val sandbox = page == SANDBOX
        val scenarios = content?.scenarios.orEmpty().filter { it.kind == GameContentSnapshot.ScenarioKind.SANDBOX }
            .associateBy { it.mapId }
        val maps = state.maps.filter { it.id.startsWith("maps/$category/") && it.id.endsWith(".tmx") && (!sandbox || it.id in scenarios) }
        if (maps.isEmpty()) append(note("此分类中没有可用地图"))
        maps.forEach { map ->
            val click = action {
                when {
                    room != null -> submit(GameCommand.ConfigureRoom(room.options.copy(mapId = map.id)), ::previous)
                    sandbox -> request(GameContentRequest.StartScenario(scenarios.getValue(map.id).id, difficulty, sandboxSelection.options))
                    page == SKIRMISH -> submit(GameCommand.StartSinglePlayer(map.id, difficulty, skirmish.options))
                    else -> submit(GameCommand.StartSinglePlayer(map.id, difficulty))
                }
            }
            val preview = escapeRml(map.id.removeSuffix(".tmx") + "_map.png")
            append("""<div class="tile" onclick="$click"><div class="card"><img class="thumb" src="$preview"/>""")
            append("""<div class="caption">${escapeRml(map.title)}</div></div></div>""")
        }
    }

    private fun StringBuilder.appendFiles() {
        val files = checkNotNull(content)
        val saves = page == SAVES
        val error = files.errors[if (saves) GameContentCapability.SAVES else GameContentCapability.REPLAYS]
        if (error != null) append(note(error))
        else if (saves) {
            if (files.saves.isEmpty()) append(note("暂无存档"))
            files.saves.forEach { append(button(it.title, "row") { request(GameContentRequest.LoadSave(it.id)) }) }
        } else {
            if (files.replays.isEmpty()) append(note("暂无回放"))
            files.replays.forEach { append(button(it.title, "row") { request(GameContentRequest.PlayReplay(it.id)) }) }
        }
        if (saves) append(button(text("singlePlayer.loadReplay")) { open(REPLAYS) })
    }

    private fun StringBuilder.appendLobby() {
        if (state.phase == GamePhase.CONNECTING) {
            append(note("正在连接 $address"))
            append(button("取消连接") { submit(GameCommand.CancelJoin) })
            return
        }
        if (form != null) return appendConnection()
        append(button("玩家名称　$player") { prompt("玩家名称", player) {
            if (it.isBlank()) show("玩家名称不能为空") else { player = it.trim(); dirty = true }
        } })
        append(button("直接加入") { prompt("服务器地址", address) {
            address = it.trim()
            editConnection(Form.JOIN)
        } })
        append(button("创建房间") { editConnection(Form.HOST) })
        val directory = content
        navigation.unavailableReason(SERVERS, state, directory)?.let { append(note(it)); return }
        val capability = GameContentCapability.SERVER_DIRECTORY
        if (capability in checkNotNull(directory).loading) { append(note("正在刷新服务器列表…")); return }
        append(button("刷新服务器列表") { queried = true; request(GameContentRequest.RefreshServers) })
        directory.errors[capability]?.let { append(note(it)); return }
        if (queried && directory.servers.isEmpty()) append(note("暂无服务器"))
        directory.servers.forEach { server ->
            val label = "${server.title}　${server.players}/${server.maxPlayers}　${server.mapTitle}　${server.version}" +
                if (server.passwordRequired) "　需密码" else ""
            if (server.unavailableReason != null) append(note("$label　${server.unavailableReason}"))
            else append(button(label, "row") {
                address = server.address
                if (server.passwordRequired || player.isBlank()) editConnection(Form.JOIN)
                else submit(GameCommand.JoinServer(address, player))
            })
        }
    }

    private fun editConnection(next: Form?) {
        // 地址与名称可供重试，密码只属于本次表单。
        pageGeneration++
        form = next
        password = ""
        show("")
    }

    private fun StringBuilder.appendConnection() {
        if (form == Form.JOIN) append(button("服务器地址　$address") {
            prompt("服务器地址", address) { address = it.trim(); editConnection(Form.JOIN) }
        })
        append(button("房间密码　" + if (password.isEmpty()) "未设置" else "******") {
            prompt(PasswordInput.ROOM, "") { password = it; dirty = true }
        })
        if (form == Form.HOST) {
            append(button("启用模组　" + if (useMods) "是" else "否") { useMods = !useMods; dirty = true })
            append(button("创建私有房间") { submit(GameCommand.HostRoom(player, password.ifEmpty { null }, false, useMods)) })
            append(button("创建公开房间") { submit(GameCommand.HostRoom(player, password.ifEmpty { null }, true, useMods)) })
        } else append(button("加入游戏") {
            if (address.isBlank()) show("请填写服务器地址")
            else submit(GameCommand.JoinServer(address, player, password.ifEmpty { null }))
        })
        append(button("取消") { editConnection(null) })
    }

    private fun StringBuilder.appendRoom(room: RoomSnapshot) {
        if (leaving) {
            append(note(if (room.localIsHost) "离开将关闭房间并断开所有玩家的连接" else "离开将断开与房主的连接"))
            append(button("取消", click = ::toggleLeave))
            append(button("确认离开") { submit(GameCommand.LeaveGame()) })
            return
        }
        editingRoom?.let { return appendRoomOptions(it) }
        editingPlayer?.let { id ->
            val player = room.players.find { it.id == id }
            if (player == null) append(note("该玩家已离开"))
            else {
                append(note(player.name))
                (0..9).forEach { team ->
                    append(button("队伍 ${team + 1}", "choice") { submit(GameCommand.SetPlayerTeam(id, team), ::closeRoomOptions) })
                }
                append(button("观战") { submit(GameCommand.SetPlayerTeam(id, -3, true), ::closeRoomOptions) })
            }
            append(button("取消", click = ::closeRoomOptions))
            return
        }
        val config = room.options
        val map = state.maps.find { it.id == config.mapId }
        if (map != null && map.id.startsWith("maps/skirmish/")) {
            val src = escapeRml(map.id.removeSuffix(".tmx") + "_map.png")
            append("""<img class="roomMap" src="$src"/>""")
        }
        if (room.localIsHost) {
            append(button("选择地图　${map?.title ?: config.mapId}") { category = "skirmish"; open(MAPS) })
            append(button("游戏规则") { editingRoom = config; dirty = true })
        } else append(note(map?.title ?: config.mapId))
        val fog = roomFog.getOrNull(config.fog).orEmpty()
        val credits = roomCredits.getOrNull(config.startingCredits) ?: config.startingCredits.toString()
        append(note("$fog　初始资金 $credits　收入 ${config.incomeMultiplier}×"))
        room.players.forEach { player ->
            val title = player.name + if (player.spectator) "　观战" else "　队伍 ${player.team + 1}"
            if (room.localIsHost || player.local) append(button("$title　▼", "choice") {
                editingPlayer = player.id; dirty = true
            }) else append(note(title))
        }
        if (room.canStart) append(button("开始游戏", "button primary") { submit(GameCommand.StartGame) })
        append(button("发送聊天") { prompt("聊天", "") {
            if (it.isNotBlank()) submit(GameCommand.SendChat(it))
        } })
        append(button("离开房间", click = ::toggleLeave))
    }

    private fun toggleLeave() {
        leaving = !leaving
        show("")
    }

    private fun closeRoomOptions() {
        editingRoom = null
        editingPlayer = null
        show("")
    }

    private fun StringBuilder.appendRoomOptions(config: RoomOptions) {
        // 所有选择先写入草稿。按返回键放弃，应用时只提交一次，并保留房间的最新地图。
        fun option(title: String, value: String, change: () -> RoomOptions) {
            append(button("$title　$value　▼", "choice") { editingRoom = change(); dirty = true })
        }
        option("初始资金", roomCredits.getOrNull(config.startingCredits) ?: config.startingCredits.toString()) {
            config.copy(startingCredits = if (config.startingCredits in 0 until roomCredits.lastIndex) config.startingCredits + 1 else 0)
        }
        option("收入", "${config.incomeMultiplier}×") {
            config.copy(incomeMultiplier = roomIncome[(roomIncome.indexOf(config.incomeMultiplier) + 1) % roomIncome.size])
        }
        option("战争迷雾", roomFog.getOrNull(config.fog) ?: config.fog.toString()) {
            config.copy(fog = if (config.fog in 0 until roomFog.lastIndex) config.fog + 1 else 0)
        }
        option("初始单位", roomUnits.getOrNull(config.startingUnits - 1) ?: config.startingUnits.toString()) {
            config.copy(startingUnits = if (config.startingUnits in 1 until roomUnits.size) config.startingUnits + 1 else 1)
        }
        option("人机难度", difficultyName(config.aiDifficulty)) { config.copy(aiDifficulty = nextDifficulty(config.aiDifficulty)) }
        option("禁止核武", if (config.noNukes) "开" else "关") { config.copy(noNukes = !config.noNukes) }
        option("共享控制", if (config.sharedControl) "开" else "关") { config.copy(sharedControl = !config.sharedControl) }
        append(button("应用", "button primary") {
            val current = state.room ?: return@button
            submit(GameCommand.ConfigureRoom(config.copy(mapId = current.options.mapId)), ::closeRoomOptions)
        })
        append(button("取消", click = ::closeRoomOptions))
    }

    private fun initialDifficulty() = state.settings.find { it.id == "aiDifficulty" }?.value?.toInt() ?: 0
    private fun nextDifficulty(level: Int) = if (level in -2..2) level + 1 else -2
    private fun difficultyName(level: Int) = listOf("非常简单", "简单", "中等", "困难", "非常困难", "不可能").getOrNull(level + 2) ?: level.toString()

    private fun change(setting: GameSetting, value: String) {
        if (setting.value == value) changes.remove(setting.id) else changes[setting.id] = value
    }

    private fun saveSettings() {
        if (saving) return
        if (changes.isEmpty()) return previous()
        saving = true
        client.submit(GameCommand.ApplySettings(changes.toMap()), onPage { result ->
            saving = false
            if (result is CommandResult.Rejected) show(result.message)
            else { changes.clear(); previous() }
        })
    }

    private fun StringBuilder.appendSettings() {
        append("""<div class="settings">""")
        val sections = state.settings.groupBy {
            when (it.id) {
                "masterVolume", "musicVolume", "gameVolume", "enableSounds" -> "audio"
                "showFps", "renderClouds", "renderDoubleScale", "shaderEffects", "teamShaders" -> "graphics"
                "autosaving", "saveMultiplayerReplays", "replaysShowRecordedChat" -> "replays"
                else -> "gameplay"
            }
        }
        listOf("gameplay", "audio", "graphics", "replays").forEach { key ->
            val fields = sections[key] ?: return@forEach
            append("""<div class="section">${escapeRml(text("settings.heading.$key"))}</div>""")
            fields.forEach { field ->
                val id = "option${actions.size}"
                val value = changes[field.id] ?: field.value
                val label = escapeRml(strings.getProperty("menus.settings.option.${field.id}", field.title))
                fun updateValue(next: String) {
                    change(field, next)
                    RmlNative.setInnerRml(native, id, settingValue(field, next, label))
                }
                if (field.id in listOf("masterVolume", "gameVolume", "musicVolume", "scrollSpeed")) {
                    val speed = field.id == "scrollSpeed"
                    val change = action {
                        val next = checkNotNull(RmlNative.getAttribute(native, "range$id", "value")).toFloat()
                        updateValue(next.toString())
                    }
                    append("""<div class="option"><div id="$id">${settingValue(field, value, label)}</div>""")
                    append("""<input class="range" type="range" id="range$id" min="${if (speed) 0.1 else 0}" max="${if (speed) 4 else 1}" step="0.01" value="${escapeRml(value)}" onchange="$change"/></div>""")
                } else {
                    val click = action {
                        val current = changes[field.id] ?: field.value
                        when {
                            field.kind == SettingKind.BOOLEAN -> updateValue((!current.toBooleanStrict()).toString())
                            field.id == "aiDifficulty" -> updateValue(nextDifficulty(current.toInt()).toString())
                            field.kind == SettingKind.CHOICE && field.choices.isEmpty() -> show("当前设置没有可用选项")
                            field.kind == SettingKind.CHOICE -> openChoices(field, current, ::updateValue)
                            else -> prompt(field.title, current) { change(field, it); dirty = true }
                        }
                    }
                    append("""<div class="option" id="$id" onclick="$click">${settingValue(field, value, label)}</div>""")
                }
            }
        }
        append("</div>")
    }

    private fun openChoices(field: GameSetting, current: String, updateValue: (String) -> Unit) {
        // 只替换选择层，保留设置列表的滚动位置和未保存的修改。
        choiceStart = actions.size
        val options = buildString {
            append("""<div class="shade"><div class="picker scroll">""")
            append("""<div class="pickerTitle">${escapeRml(field.title)}</div>""")
            field.choices.forEach { choice ->
                val selected = if (choice == current) " selected" else ""
                append(button(choice, "pick$selected") {
                    updateValue(choice)
                    closeChoices()
                })
            }
            append(button("取消", "pick cancel", ::closeChoices))
            append("</div></div>")
        }
        RmlNative.setInnerRml(native, "settingsChoices", options)
    }

    private fun closeChoices() {
        val start = choiceStart ?: return
        RmlNative.setInnerRml(native, "settingsChoices", "")
        actions.subList(start, actions.size).clear()
        choiceStart = null
    }

    private fun settingValue(field: GameSetting, value: String, label: String): String {
        if (field.kind == SettingKind.BOOLEAN) {
            val check = if (value.toBooleanStrict()) """<span class="check on">✓</span>""" else """<span class="check"/>"""
            return check + label
        }
        val display = when (field.id) {
            "aiDifficulty" -> difficultyName(value.toInt())
            "masterVolume", "gameVolume", "musicVolume", "scrollSpeed" -> "${(value.toFloat() * 100).roundToInt()}%"
            else -> value
        }
        val indicator = if (field.kind == SettingKind.CHOICE) " ▼" else ""
        return """$label　<span class="value">${escapeRml(display)}$indicator</span>"""
    }

    /** 处理返回键、主触点和滚动。游戏运行期间交由宿主处理。 */
    fun input(event: UiInput): Boolean {
        val backKey = event is UiInput.KeyDown && event.keyCode in listOf(Input.Keys.BACK, Input.Keys.ESCAPE)
        if (playing) return false
        if (saving) return true
        when {
            backKey -> back()
            event is UiInput.PointerDown && event.pointer == 0 -> {
                cancelTouch()
                down = event
                lastY = event.y
                scrolling = false
                sliding = false
                RmlNative.pointerMove(native, event.x, event.y)
                // 设置页的滑条在按下时立即改值，等手势确定后再交给它。
                if (page != SETTINGS) press()
            }
            event is UiInput.PointerDrag && event.pointer == 0 -> drag(event)
            event is UiInput.PointerUp && event.pointer == 0 -> {
                if (down == null) return true
                if (event.x < 0 || event.y < 0) cancelTouch()
                else if (!scrolling) {
                    if (!pressed) press()
                    RmlNative.pointerMove(native, event.x, event.y)
                    RmlNative.pointerButton(native, 0, false)
                    pressed = false
                }
                down = null
            }
            event is UiInput.Scroll -> RmlNative.scroll(native, event.x, event.y)
        }
        update()
        return true
    }

    private fun press() {
        RmlNative.pointerButton(native, 0, true)
        pressed = true
    }

    private fun cancelTouch() {
        down = null
        if (!pressed) return
        // 在文档外释放，阻止取消和滚动被解释为一次点击。
        RmlNative.pointerMove(native, -1, -1)
        RmlNative.pointerButton(native, 0, false)
        pressed = false
    }

    private fun drag(event: UiInput.PointerDrag) {
        val start = down ?: return
        val dx = abs(event.x - start.x)
        val dy = abs(event.y - start.y)
        if (!sliding && !scrolling) {
            if (maxOf(dx, dy) < 8 * density) return
            sliding = page == SETTINGS && choiceStart == null && dx > dy
            scrolling = !sliding
            if (sliding) press()
            else if (pressed) {
                cancelTouch()
                down = start
                RmlNative.pointerMove(native, start.x, start.y)
            }
        }
        if (sliding) RmlNative.pointerMove(native, event.x, event.y)
        else {
            // RmlUi 的 Context::ProcessMouseWheel 每单位滚动 80dp。
            RmlNative.scroll(native, 0f, (lastY - event.y) / (80f * density))
            lastY = event.y
        }
    }
}
