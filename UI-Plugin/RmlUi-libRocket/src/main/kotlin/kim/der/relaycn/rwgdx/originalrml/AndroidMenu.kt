package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Input
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwframework.ui.GamePage.*
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.rmlui.RmlNative
import java.util.Properties
import kotlin.math.abs
import kotlin.math.roundToInt

/** 布局只来自插件。图像沿用宿主 APK 的 drawable 和内置地图资源。 */
internal fun mobileResource(source: String, images: UiAssets, asset: (String) -> ByteArray): ByteArray {
    val path = source.removePrefix("rw-mobile/")
    return when {
        path == "menu.rml" || path == "menu.rcss" ->
            checkNotNull(AndroidMenu::class.java.getResourceAsStream("/rw-mobile/$path")) { "缺少移动布局 $path" }
                .use { it.readBytes() }
        path.startsWith("drawable/") && path.endsWith(".png") ->
            images.image(path.removePrefix("drawable/").removeSuffix(".png"))
        path.startsWith("maps/") && path.endsWith("_map.png") && originalResourcePath(path) == path -> asset(path)
        else -> error("不支持的移动界面资源 $source")
    }
}

/** 使用 APK 布局对应的页面与触控动作。保留逻辑状态，Surface 重建时只替换文档句柄。 */
internal class AndroidMenu(private val client: GameClient, private val host: UiHost, private val strings: Properties) {
    private val navigation = GameNavigation()
    val page get() = navigation.page
    private var state = client.snapshot()
    private val content get() = (client as? GameContent)?.content()
    private var native = 0L
    private var pageGeneration = 0L
    private val actions = mutableListOf<() -> Unit>()
    private val pending = ArrayDeque<() -> Unit>()
    private var dirty = true
    private var message = ""
    private var help = 0
    private var category = "normal"
    private var difficulty = initialDifficulty()
    private var player = state.playerName
    private var address = ""
    private val changes = mutableMapOf<String, String>()
    private var saving = false
    private var down: UiInput.PointerDown? = null
    private var scrolling = false
    private var sliding = false
    private var lastY = 0

    init { navigation.synchronize(state) }

    fun bind(handle: Long) {
        native = handle
        pending.clear()
        down = null
        RmlNative.loadDocumentPath(handle, "rw-mobile/menu.rml")
        dirty = true
    }

    fun snapshot(next: GameSnapshot) {
        if (next.phase != state.phase) {
            // 入房握手仍属于大厅。连接失败时保留地址和拒绝原因，允许直接重试。
            val joining = page == MULTIPLAYER && (next.phase == GamePhase.CONNECTING ||
                state.phase == GamePhase.CONNECTING && next.phase == GamePhase.MENU)
            navigation.synchronize(next)
            if (joining) navigation.open(MULTIPLAYER) else {
                pageGeneration++
                message = ""
            }
            help = 0
            saving = false
            changes.clear()
            down = null
        }
        // 存档等目录由 GameContent 单独发布，游戏快照可以保持不变。
        if (state != next || page == SAVES || page == REPLAYS || page == MODS) dirty = true
        state = next
    }

    fun close() { pageGeneration++ }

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

    fun enqueue(id: String) {
        pending.addLast(actions[id.removePrefix("script:").toInt()])
    }

    fun update() {
        // 原生回调栈返回后再修改 DOM，切页时丢弃上页残留的触摸和动作。
        while (pending.isNotEmpty() && !dirty) pending.removeFirst().invoke()
        if (!dirty) return
        pending.clear()
        actions.clear()
        down = null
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
        if (!navigation.back()) return host.requestExit()
        pageGeneration++
        show("")
    }

    private fun back() {
        when {
            saving -> return
            message.isNotEmpty() -> show("")
            help > 0 -> { help = 0; dirty = true }
            state.phase == GamePhase.CONNECTING -> submit(GameCommand.CancelJoin)
            page == PAUSE -> submit(GameCommand.ResumeGame)
            page == ROOM -> submit(GameCommand.LeaveGame())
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
        host.requestTextInput(title, initial, onPage { value -> if (value != null) action(value) })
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
            else if (command is GameContentRequest.SaveGame) show("游戏已保存")
        })
    }

    private fun text(key: String) = checkNotNull(strings.getProperty("menus.$key")) { "缺少翻译 $key" }
    private fun button(label: String, style: String = "button", click: () -> Unit) =
        """<div><div class="$style" onclick="${action(click)}">${escapeRml(label)}</div></div>"""
    private fun note(label: String) = """<div class="note">${escapeRml(label)}</div>"""

    private fun layout(): String = buildString {
        if (help > 0) {
            append("""<div class="guide" style="decorator: image(drawable/help$help.png contain);" onclick="${action {
                help = (help + 1) % 5
                dirty = true
            }}"/>""")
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
            val maps = page in listOf(CAMPAIGN, SKIRMISH, CHALLENGE, MAPS)
            val chooseDifficulty = maps && state.room == null
            val background = when (page) {
                SETTINGS -> "metal"
                SINGLE_PLAYER, CAMPAIGN, SKIRMISH, CHALLENGE, MAPS -> ""
                else -> "sheet"
            }
            val title = if (maps) text("singlePlayer.mapSelect.title") else page.title
            append("""<div class="screen $background"><div class="heading">${escapeRml(title)}</div>""")
            if (chooseDifficulty) {
                append("""<div class="choices"><span class="choice" onclick="${action {
                    difficulty = nextDifficulty(difficulty)
                    dirty = true
                }}">人机难度　${difficultyName(difficulty)} ▼</span>""")
                if (page == SKIRMISH) append("""<span>　最多 4 个 AI　对抗玩家</span>""")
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
                    row("sandbox") { show("当前安卓宿主尚未提供沙盒编辑器") }
                    row("custom") { show("当前安卓宿主尚未提供外部地图目录") }
                    row("loadSave") { open(SAVES) }
                }
                page == SETTINGS -> appendSettings()
                page == PAUSE -> {
                    append(button("继续游戏") { submit(GameCommand.ResumeGame) })
                    if (state.room == null && content?.capabilities?.contains(GameContentCapability.SAVE_GAME) == true)
                        append(button("保存游戏") { prompt("存档名称", "") { request(GameContentRequest.SaveGame(it)) } })
                    append(button(text("front.settings")) { open(SETTINGS) })
                    append(button("返回主菜单") { submit(GameCommand.LeaveGame()) })
                }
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
    }

    private fun StringBuilder.appendMaps() {
        val room = state.room
        val maps = state.maps.filter { it.id.startsWith("maps/$category/") && it.id.endsWith(".tmx") }
        if (maps.isEmpty()) append(note("此分类中没有可用地图"))
        maps.forEach { map ->
            val click = action {
                if (room == null) submit(GameCommand.StartSinglePlayer(map.id, difficulty))
                else submit(GameCommand.ConfigureRoom(room.options.copy(mapId = map.id)), ::previous)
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
        append(button("玩家名称　$player") { prompt("玩家名称", player) { player = it.trim(); dirty = true } })
        append(button("直接加入") { prompt("服务器地址", address) {
            address = it.trim()
            submit(GameCommand.JoinServer(address, player))
        } })
        append(button("创建房间") { submit(GameCommand.HostRoom(player)) })
        navigation.unavailableReason(SERVERS, state, content)?.let { append(note(it)) }
    }

    private fun StringBuilder.appendRoom(room: RoomSnapshot) {
        val map = state.maps.find { it.id == room.options.mapId }?.title ?: room.options.mapId
        if (room.localIsHost) append(button("选择地图　$map") { category = "skirmish"; open(MAPS) })
        else append(note(map))
        room.players.forEach { append(note(it.name + if (it.spectator) "　观战" else "　队伍 ${it.team + 1}")) }
        append(button("发送聊天") { prompt("聊天", "") {
            if (it.isNotBlank()) submit(GameCommand.SendChat(it))
        } })
        if (room.canStart) append(button("开始游戏") { submit(GameCommand.StartGame) })
        append(button("离开房间") { submit(GameCommand.LeaveGame()) })
    }

    private fun initialDifficulty() = state.settings.find { it.id == "aiDifficulty" }?.value?.toInt() ?: 0
    private fun nextDifficulty(level: Int) = if (level == 3) -2 else level + 1
    private fun difficultyName(level: Int) = listOf("非常简单", "简单", "中等", "困难", "非常困难", "不可能")[level + 2]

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
                            field.kind == SettingKind.CHOICE -> updateValue(field.choices[(field.choices.indexOf(current) + 1) % field.choices.size])
                            else -> prompt(field.title, current) { change(field, it); dirty = true }
                        }
                    }
                    append("""<div class="option" id="$id" onclick="$click">${settingValue(field, value, label)}</div>""")
                }
            }
        }
        append("</div>")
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
        return """$label　<span class="value">${escapeRml(display)}</span>"""
    }

    fun input(event: UiInput): Boolean {
        val backKey = event is UiInput.KeyDown && event.keyCode in listOf(Input.Keys.BACK, Input.Keys.ESCAPE)
        if (state.phase == GamePhase.PLAYING) {
            if (backKey) submit(GameCommand.PauseGame)
            return backKey
        }
        if (saving) return true
        when {
            backKey -> back()
            event is UiInput.PointerDown && event.pointer == 0 -> {
                down = event
                lastY = event.y
                scrolling = false
                sliding = false
                RmlNative.pointerMove(native, event.x, event.y)
            }
            event is UiInput.PointerDrag && event.pointer == 0 -> drag(event)
            event is UiInput.PointerUp && event.pointer == 0 -> {
                if (down == null) return true
                down = null
                if (!scrolling) {
                    if (!sliding) RmlNative.pointerButton(native, 0, true)
                    RmlNative.pointerMove(native, event.x, event.y)
                    RmlNative.pointerButton(native, 0, false)
                }
            }
            event is UiInput.Scroll -> RmlNative.scroll(native, event.x, event.y)
        }
        update()
        return true
    }

    private fun drag(event: UiInput.PointerDrag) {
        val start = down ?: return
        val dx = abs(event.x - start.x)
        val dy = abs(event.y - start.y)
        if (!sliding && !scrolling) {
            if (maxOf(dx, dy) < 8 * host.density) return
            // 等手势方向确定后才发送按下，避免竖滚时误改滑条或选择地图。
            sliding = page == SETTINGS && dx > dy
            scrolling = !sliding
            if (sliding) RmlNative.pointerButton(native, 0, true)
        }
        if (sliding) RmlNative.pointerMove(native, event.x, event.y)
        else {
            // RmlUi 的 Context::ProcessMouseWheel 每单位滚动 80dp。
            RmlNative.scroll(native, 0f, (lastY - event.y) / (80f * host.density))
            lastY = event.y
        }
    }
}
