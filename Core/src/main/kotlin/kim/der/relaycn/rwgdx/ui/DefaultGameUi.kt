package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.scenes.scene2d.utils.Drawable
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.graphics.GameFonts

/** 仅消费 DTO 和命令；不持有引擎、平台 Activity 或业务订阅。 */
class DefaultGameUi(private val theme: GameUiTheme = StandardGameUiTheme) : GameUi {
    override val showsGameBackground get() = theme.showsGameBackground
    private enum class Page { HOME, SINGLE, HOST, JOIN, ROOM, MAPS, SETTINGS, PAUSE, CONNECTING, CLOSED }

    private lateinit var client: GameClient
    private lateinit var host: UiHost
    private var stage: Stage? = null
    private var skin: Skin? = null
    private var generator: FreeTypeFontGenerator? = null
    private lateinit var root: Table
    private lateinit var body: Table
    private lateinit var scroller: ScrollPane
    private var state = GameSnapshot()
    private var page = Page.HOME
    private var mapReturn = Page.SINGLE
    private var settingsReturn = Page.HOME
    private var dirty = true
    private var closed = false
    private var suspended = false
    private var pending = false
    private var status = ""
    private var error = false
    private var playerName = "Player"
    private var address = ""
    private var password = ""
    private var publicRoom = false
    private var useMods = true
    private var singleMap = ""
    private var difficulty = 0
    private var roomOptions = RoomOptions()
    private var chatDraft = ""
    private var teamChat = false
    private val messages = ArrayDeque<String>()
    private val settingEdits = linkedMapOf<String, String>()
    private val buttons = mutableListOf<TextButton>()
    private val pressedPointers = mutableSetOf<Pair<Int, Int>>()
    private var focused = -1
    private var renderedPage: Page? = null
    private val lobby get() = state.room?.takeIf { state.phase == GamePhase.ROOM }
    private val canStartRoom get() = lobby?.let { it.canStart && (!it.localIsHost || roomOptions == it.options) } == true
    private val canReturnToRoom get() = state.phase == GamePhase.PAUSED && state.room?.localIsHost == true

    override fun attach(client: GameClient, host: UiHost) {
        check(stage == null && !closed) { "UI cannot be attached twice" }
        this.client = client
        this.host = host
        state = client.snapshot()
        playerName = state.playerName
        skin = createSkin()
        stage = Stage(ScreenViewport().apply { unitsPerPixel = 1f / host.density.coerceIn(1f, 3f) })
        root = Table().apply {
            setFillParent(true)
            pad(16f)
            background = theme.background(this@DefaultGameUi.skin!!)
        }
        stage!!.addActor(root)
        page = phasePage(state.phase)
        state.room?.let { roomOptions = it.options }
        resize(host.width, host.height)
    }

    private fun createSkin(): Skin {
        val result = Skin()
        skin = result // attach 失败时 Controller.close 也能释放已经创建的资源。
        val file = GameFonts.resolve()
        val font = run {
            val source = FreeTypeFontGenerator(file)
            generator = source
            source.generateFont(FreeTypeFontGenerator.FreeTypeFontParameter().apply {
                size = theme.fontSize
                incremental = true
                characters = FreeTypeFontGenerator.DEFAULT_CHARS
            })
        }
        result.add("default-font", font)
        val pixels = Pixmap(1, 1, Pixmap.Format.RGBA8888)
        val texture = try {
            pixels.setColor(Color.WHITE)
            pixels.fill()
            Texture(pixels)
        } finally { pixels.dispose() }
        result.add("pixel-texture", texture)
        result.add("pixel", TextureRegionDrawable(TextureRegion(texture)), Drawable::class.java)
        result.add("default", Label.LabelStyle(font, Color.WHITE))
        result.add("default", TextButton.TextButtonStyle().apply {
            this.font = font
            fontColor = Color.WHITE
            disabledFontColor = Color.valueOf("ABB4BF")
            up = result.newDrawable("pixel", Color.valueOf("264357"))
            over = result.newDrawable("pixel", Color.valueOf("356080"))
            down = result.newDrawable("pixel", Color.valueOf("166546"))
            checked = result.newDrawable("pixel", Color.valueOf("166546"))
            disabled = result.newDrawable("pixel", Color.valueOf("26313C"))
        })
        result.add("default", ScrollPane.ScrollPaneStyle())
        theme.configure(result)
        return result
    }

    override fun onSnapshot(snapshot: GameSnapshot) {
        if (closed || snapshot == state) return
        val previous = state
        state = snapshot
        // 业务阶段只能由快照推进，提交 Host/Join/Start 不会提前跳页。
        if (previous.phase != snapshot.phase) {
            cancelPointers()
            page = phasePage(snapshot.phase)
            status = ""
            error = false
        }
        if (snapshot.room?.options != previous.room?.options || snapshot.room?.localIsHost != previous.room?.localIsHost) {
            roomOptions = snapshot.room?.options ?: RoomOptions()
        }
        dirty = true
    }

    override fun onEvent(event: GameEvent) {
        if (closed) return
        when (event) {
            is GameEvent.Chat -> {
                messages.addLast("${if (event.teamOnly) "[Team] " else ""}${event.playerName}: ${event.message}")
                while (messages.size > 12) messages.removeFirst()
            }
            is GameEvent.Error -> showStatus(event.message, true)
            is GameEvent.Notice -> showStatus("${event.title}: ${event.message}")
            is GameEvent.Loading -> showStatus(event.message + (event.progress?.let {
                " (${(it.coerceIn(0f, 1f) * 100).toInt()}%)"
            } ?: ""))
        }
        dirty = true
    }

    override fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) stage?.viewport?.update(width, height, true)
        dirty = true
    }

    override fun render(deltaSeconds: Float) {
        if (closed || suspended || state.phase == GamePhase.PLAYING) return
        if (dirty) rebuild()
        stage?.viewport?.apply()
        stage?.act(deltaSeconds.coerceIn(0f, 0.1f))
        stage?.draw()
    }

    private fun phasePage(phase: GamePhase) = when (phase) {
        GamePhase.MENU -> Page.HOME
        GamePhase.CONNECTING -> Page.CONNECTING
        GamePhase.ROOM -> Page.ROOM
        GamePhase.PAUSED, GamePhase.PLAYING -> Page.PAUSE
        GamePhase.CLOSED -> Page.CLOSED
    }

    private fun open(next: Page) { cancelPointers(); page = next; dirty = true; focused = -1 }
    private fun showStatus(text: String, failed: Boolean = false) {
        status = text; error = failed; dirty = true
    }

    private fun rebuild() {
        // 网络快照与聊天可在按下和松开之间到达，原 Actor 需要先收到配对事件。
        if (pressedPointers.isNotEmpty()) return
        dirty = false
        // 同页快照或选项更新保留浏览位置；换页才回到顶部。
        val samePage = renderedPage == page
        val scrollY = if (samePage && ::scroller.isInitialized) scroller.scrollY else 0f
        val focusKey = if (samePage) buttons.getOrNull(focused)?.name else null
        renderedPage = page
        root.clearChildren()
        buttons.clear()
        focused = -1
        stage?.keyboardFocus = null
        val title = when (page) {
            Page.HOME -> "Rusted Warfare"
            Page.SINGLE -> "Single player"
            Page.HOST -> "Create room"
            Page.JOIN -> "Join server"
            Page.ROOM -> "Room"
            Page.MAPS -> "Choose map"
            Page.SETTINGS -> "Settings"
            Page.PAUSE -> "Paused"
            Page.CONNECTING -> "Connecting"
            Page.CLOSED -> "Disconnected"
        }
        val home = page == Page.HOME
        root.add(theme.heading(title, home, skin!!)).height(theme.headingHeight(home))
            .growX().maxWidth(theme.contentWidth(home)).padBottom(12f).row()
        if (status.isNotBlank() || pending) {
            val notice = Label(if (status.isNotBlank()) status else "Please wait...", skin)
            notice.setWrap(true)
            if (error) notice.color = Color.valueOf("FFB5B5")
            root.add(notice).growX().maxWidth(760f).padBottom(12f).row()
        }
        body = Table().apply { top(); defaults().growX().padBottom(8f) }
        scroller = ScrollPane(body, skin).apply {
            setScrollingDisabled(true, false)
            setFadeScrollBars(false)
        }
        root.add(scroller).grow().maxWidth(theme.contentWidth(home))
        when (page) {
            Page.HOME -> {
                button("Single player") { open(Page.SINGLE) }
                button("Create room") { open(Page.HOST) }
                button("Join server") { open(Page.JOIN) }
                if (state.canResume) commandButton("Resume game", GameCommand.ResumeGame)
                button("Settings") { settingsReturn = page; open(Page.SETTINGS) }
                button("Exit") { host.requestExit() }
            }
            Page.SINGLE -> {
                val selected = state.maps.firstOrNull { it.id == singleMap } ?: state.maps.firstOrNull()
                singleMap = selected?.id.orEmpty()
                button("Map: ${selected?.title ?: "No maps available"}") { mapReturn = page; open(Page.MAPS) }
                button("AI difficulty: $difficulty") { difficulty = if (difficulty >= 3) -2 else difficulty + 1; dirty = true }
                commandButton("Start game", GameCommand.StartSinglePlayer(singleMap, difficulty), singleMap.isNotBlank())
                button("Back") { open(Page.HOME) }
            }
            Page.HOST, Page.JOIN -> connectionForm()
            Page.CONNECTING -> {
                label("Waiting for the server...")
                button("Cancel joining") { submit(GameCommand.CancelJoin, allowWhilePending = true) }
            }
            Page.ROOM -> roomForm()
            Page.MAPS -> {
                // Client 通过当前阶段的快照提供候选地图。
                if (state.maps.isEmpty()) label("No maps available")
                state.maps.forEach { map -> button(map.title) {
                    if (state.maps.none { it.id == map.id }) return@button
                    if (mapReturn == Page.ROOM) {
                        if (lobby?.localIsHost != true) return@button
                        roomOptions = roomOptions.copy(mapId = map.id)
                    } else singleMap = map.id
                    open(mapReturn)
                } }
                button("Back") { open(mapReturn) }
            }
            Page.SETTINGS -> settingsForm()
            Page.PAUSE -> {
                commandButton("Continue", GameCommand.ResumeGame)
                button("Settings") { settingsReturn = page; open(Page.SETTINGS) }
                if (canReturnToRoom) button("Return to room", !pending) {
                    if (canReturnToRoom) submit(GameCommand.ReturnToRoom)
                }
                commandButton("Leave game", GameCommand.LeaveGame())
            }
            Page.CLOSED -> button("Exit") { host.requestExit() }
        }
        stage?.scrollFocus = scroller
        root.validate()
        scroller.scrollY = scrollY
        scroller.updateVisualScroll()
        focused = buttons.indexOfFirst { it.name == focusKey && focusKey != null && !it.isDisabled }
        buttons.getOrNull(focused)?.let { button ->
            button.color = Color.valueOf("99E9FF")
            stage?.keyboardFocus = button
        }
    }

    private fun connectionForm() {
        edit("Player name", playerName) { value ->
            if (value.isBlank()) showStatus("Enter a player name", true) else playerName = value.trim()
        }
        if (page == Page.JOIN) edit("Server address", address) { address = it.trim() }
        button("Password: ${if (password.isEmpty()) "None" else "********"}") {
            prompt("Password (empty for none)", password) { password = it }
        }
        if (page == Page.HOST) {
            toggle("Public room", publicRoom) { publicRoom = it }
            toggle("Use mods", useMods) { useMods = it }
            commandButton("Create room", GameCommand.HostRoom(playerName.trim(), password.takeIf { it.isNotEmpty() }, publicRoom, useMods), playerName.isNotBlank())
        } else {
            commandButton("Join", GameCommand.JoinServer(address, playerName.trim(), password.takeIf { it.isNotEmpty() }), address.isNotBlank() && playerName.isNotBlank())
            if (pending) button("Cancel joining") { submit(GameCommand.CancelJoin, allowWhilePending = true) }
        }
        button("Back") { open(Page.HOME) }
    }

    private fun roomForm() {
        val room = state.room ?: run { label("Waiting for room details..."); return }
        label(when {
            room.localIsHost -> "You are the host"
            room.canStart -> "You have room control"
            else -> "Waiting for the host to start"
        })
        room.players.forEach { player ->
            label("${player.name}${if (player.local) " (you)" else ""} - ${if (player.spectator) "Spectator" else "Team ${player.team}"}")
            if (canChangeTeam(player)) {
                val teamAction = when {
                    player.spectator && player.local -> "Rejoin a team"
                    player.spectator -> "Return to play: ${player.name}"
                    player.local -> "Change my team"
                    else -> "Change team: ${player.name}"
                }
                button(teamAction, !pending) { promptForTeam(player) }
                if (!player.spectator) {
                    button(if (player.local) "Spectate" else "Move to spectators: ${player.name}", !pending) {
                        if (canChangeTeam(player)) submit(GameCommand.SetPlayerTeam(player.id, player.team, spectator = true))
                    }
                }
            }
            if (canKick(player)) button("Kick: ${player.name}", !pending) {
                if (canKick(player)) submit(GameCommand.KickPlayer(player.id))
            }
        }
        if (room.localIsHost) {
            button("Map: ${state.maps.firstOrNull { it.id == roomOptions.mapId }?.title ?: roomOptions.mapId}") {
                if (lobby?.localIsHost == true) { mapReturn = Page.ROOM; open(Page.MAPS) }
            }
            integerEdit("Starting credits", roomOptions.startingCredits, 0) { roomOptions = roomOptions.copy(startingCredits = it) }
            edit("Income multiplier", roomOptions.incomeMultiplier.toString()) { raw ->
                val income = raw.toFloatOrNull()
                if (income == null || !income.isFinite() || income <= 0) showStatus("Income must be a positive number", true)
                else roomOptions = roomOptions.copy(incomeMultiplier = income)
            }
            button("Fog: ${roomOptions.fog}") { roomOptions = roomOptions.copy(fog = (roomOptions.fog + 1) % 3); dirty = true }
            integerEdit("Starting units", roomOptions.startingUnits, 1) { roomOptions = roomOptions.copy(startingUnits = it) }
            button("AI difficulty: ${roomOptions.aiDifficulty}") { roomOptions = roomOptions.copy(aiDifficulty = if (roomOptions.aiDifficulty >= 3) -2 else roomOptions.aiDifficulty + 1); dirty = true }
            toggle("No nukes", roomOptions.noNukes) { roomOptions = roomOptions.copy(noNukes = it) }
            toggle("Shared control", roomOptions.sharedControl) { roomOptions = roomOptions.copy(sharedControl = it) }
            button("Apply room settings", !pending) { applyRoomOptions() }
        } else label("Map: ${state.maps.firstOrNull { it.id == room.options.mapId }?.title ?: room.options.mapId}")
        if (room.canStart) button("Start game", canStartRoom && !pending) {
            if (canStartRoom) submit(GameCommand.StartGame)
        }
        label("Chat")
        messages.forEach { label(it) }
        edit("Message", chatDraft) { chatDraft = it }
        toggle("Team chat", teamChat) { teamChat = it }
        button("Send message", !pending && chatDraft.isNotBlank()) {
            submit(GameCommand.SendChat(chatDraft.trim(), teamChat)) { chatDraft = "" }
        }
        commandButton("Leave room", GameCommand.LeaveGame())
    }

    // 代理房主的控制权通过开局权限体现。成员可以向服务器申请调整自己。
    private fun canChangeTeam(player: PlayerSnapshot) =
        lobby?.let { player in it.players && (player.local || it.localIsHost || it.canStart) } == true

    private fun canKick(player: PlayerSnapshot) =
        !player.local && lobby?.let { it.localIsHost && player in it.players } == true

    private fun promptForTeam(player: PlayerSnapshot) {
        if (!canChangeTeam(player)) return
        prompt("Team number (0 or higher)", player.team.coerceAtLeast(0).toString()) { raw ->
            if (!canChangeTeam(player)) return@prompt
            val team = raw.trim().toIntOrNull()
            if (team == null || team < 0) showStatus("Enter a team number of 0 or higher", true)
            else submit(GameCommand.SetPlayerTeam(player.id, team))
        }
    }

    private fun applyRoomOptions() {
        if (lobby?.localIsHost != true) return
        val submitted = roomOptions
        submit(GameCommand.ConfigureRoom(submitted)) {
            // 重选同一张图时服务端配置可能保持相等，仍需以已确认的快照同步草稿。
            if (roomOptions == submitted) {
                client.snapshot().room?.takeIf { it.localIsHost }?.let { roomOptions = it.options }
            }
        }
    }

    private fun settingsForm() {
        if (state.settings.isEmpty()) label("No settings available")
        state.settings.forEach { setting ->
            val value = settingEdits[setting.id] ?: setting.value
            when (setting.kind) {
                SettingKind.BOOLEAN -> toggle(setting.title, value.equals("true", true)) { settingEdits[setting.id] = it.toString() }
                SettingKind.CHOICE -> button("${setting.title}: $value", setting.choices.isNotEmpty(), key = setting.id) {
                    settingEdits[setting.id] = setting.choices[(setting.choices.indexOf(value) + 1) % setting.choices.size]
                    dirty = true
                }
                else -> edit(setting.title, value) { raw ->
                    if (setting.kind == SettingKind.NUMBER && raw.toDoubleOrNull()?.isFinite() != true) showStatus("${setting.title}: enter a number", true)
                    else settingEdits[setting.id] = raw
                }
            }
        }
        button("Save settings", !pending && settingEdits.isNotEmpty()) {
            submit(GameCommand.ApplySettings(settingEdits.toMap())) { settingEdits.clear() }
        }
        button("Back") { open(settingsReturn) }
    }

    private fun label(text: String) {
        body.add(Label(text, skin).apply { setWrap(true) }).minHeight(28f).row()
    }

    private fun button(text: String, enabled: Boolean = true, key: String = text, action: () -> Unit) {
        val button = TextButton(text, skin).apply {
            name = key
            isDisabled = !enabled
            label.setWrap(true)
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent, actor: Actor) { if (!isDisabled) action() }
            })
        }
        buttons.add(button)
        body.add(button).minHeight(48f).row()
    }

    private fun commandButton(text: String, command: GameCommand, enabled: Boolean = true) =
        button(text, enabled && !pending) { submit(command) }

    private fun edit(title: String, value: String, changed: (String) -> Unit) =
        button("$title: ${value.ifEmpty { "(empty)" }}", key = title) { prompt(title, value, changed) }

    private fun toggle(title: String, value: Boolean, changed: (Boolean) -> Unit) =
        button("$title: ${if (value) "On" else "Off"}", key = title) { changed(!value); dirty = true }

    private fun integerEdit(title: String, value: Int, minimum: Int, changed: (Int) -> Unit) =
        edit(title, value.toString()) { raw ->
            val number = raw.toIntOrNull()
            if (number == null || number < minimum) showStatus("$title: enter a whole number >= $minimum", true)
            else changed(number)
        }

    private fun prompt(title: String, value: String, changed: (String) -> Unit) {
        host.requestTextInput(title, value) { answer -> host.post(Runnable {
            if (!closed && answer != null) { changed(answer); dirty = true }
        }) }
    }

    private var commandGeneration = 0L
    private fun submit(command: GameCommand, allowWhilePending: Boolean = false, success: () -> Unit = {}) {
        if (closed || (pending && !allowWhilePending)) return
        val generation = ++commandGeneration
        pending = true
        showStatus("Please wait...")
        client.submit(command) { result -> host.post(Runnable {
            // 取消加入后的旧连接回调和关闭后的回调不能改写当前展示状态。
            if (!closed && generation == commandGeneration) {
                pending = false
                when (result) {
                    CommandResult.Success -> { success(); showStatus("Done") }
                    is CommandResult.Rejected -> showStatus(result.message, true)
                }
            }
        }) }
    }

    override fun input(event: UiInput): Boolean {
        if (closed || suspended) return false
        val back = when (event) {
            is UiInput.KeyDown -> event.keyCode == Input.Keys.ESCAPE || event.keyCode == Input.Keys.BACK
            is UiInput.KeyUp -> event.keyCode == Input.Keys.ESCAPE || event.keyCode == Input.Keys.BACK
            else -> false
        }
        // 对局时不绘制菜单且不截取游戏输入，仅保留暂停快捷键。
        if (state.phase == GamePhase.PLAYING) {
            if (back && event is UiInput.KeyDown) submit(GameCommand.PauseGame)
            return back
        }
        if (back) {
            if (event is UiInput.KeyDown) when (page) {
                Page.PAUSE -> submit(GameCommand.ResumeGame)
                Page.CONNECTING -> submit(GameCommand.CancelJoin, allowWhilePending = true)
                Page.SETTINGS -> open(settingsReturn)
                Page.MAPS -> open(mapReturn)
                Page.SINGLE, Page.HOST, Page.JOIN -> open(Page.HOME)
                else -> Unit
            }
            return true
        }
        if (dirty) rebuild()
        if (event is UiInput.KeyDown) {
            if (event.keyCode == Input.Keys.TAB || event.keyCode == Input.Keys.DOWN || event.keyCode == Input.Keys.UP) {
                moveFocus(if (event.keyCode == Input.Keys.UP || (event.keyCode == Input.Keys.TAB && Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT))) -1 else 1)
                return true
            }
            if (event.keyCode == Input.Keys.ENTER || event.keyCode == Input.Keys.SPACE) {
                buttons.getOrNull(focused)?.takeUnless { it.isDisabled }?.toggle()
                return true
            }
        }
        stage?.let { target -> when (event) {
            is UiInput.KeyDown -> target.keyDown(event.keyCode)
            is UiInput.KeyUp -> target.keyUp(event.keyCode)
            is UiInput.Character -> target.keyTyped(event.value)
            is UiInput.PointerDown -> {
                pressedPointers.add(event.pointer to event.button)
                target.touchDown(event.x, event.y, event.pointer, event.button)
            }
            is UiInput.PointerUp -> try {
                target.touchUp(event.x, event.y, event.pointer, event.button)
            } finally { pressedPointers.remove(event.pointer to event.button) }
            is UiInput.PointerDrag -> target.touchDragged(event.x, event.y, event.pointer)
            is UiInput.PointerMove -> target.mouseMoved(event.x, event.y)
            is UiInput.Scroll -> target.scrolled(event.x, event.y)
        } }
        return true
    }

    private fun moveFocus(direction: Int) {
        if (buttons.none { !it.isDisabled }) return
        buttons.getOrNull(focused)?.color = Color.WHITE
        if (focused < 0) focused = if (direction > 0) -1 else 0
        do { focused = (focused + direction + buttons.size) % buttons.size } while (buttons[focused].isDisabled)
        val button = buttons[focused]
        button.color = Color.valueOf("99E9FF")
        stage?.keyboardFocus = button
        root.validate()
        scroller.scrollTo(button.x, button.y, button.width, button.height)
        scroller.updateVisualScroll()
    }

    private fun cancelPointers() { stage?.cancelTouchFocus(); pressedPointers.clear() }
    override fun pause() { suspended = true; cancelPointers() }
    override fun resume() { suspended = false; dirty = true }
    override fun close() {
        if (closed) return
        closed = true
        try { stage?.dispose() } finally {
            stage = null
            try { skin?.dispose() } finally { skin = null; generator?.dispose(); generator = null }
        }
    }
}
