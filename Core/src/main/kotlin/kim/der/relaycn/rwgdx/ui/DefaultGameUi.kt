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
class DefaultGameUi(
    private val theme: GameUiTheme,
    private val layout: GameUiLayout,
) : GameUi {
    /** 由主题决定菜单是否显示游戏背景。 */
    override val showsGameBackground get() = theme.showsGameBackground
    private enum class Page { HOME, SINGLE, HOST, JOIN, ROOM, MAPS, SETTINGS, PAUSE, CONNECTING, CONTENT, CLOSED }

    private lateinit var client: GameClient
    private lateinit var host: UiHost
    private var stage: Stage? = null
    private var skin: Skin? = null
    private var generator: FreeTypeFontGenerator? = null
    private lateinit var root: Table
    private lateinit var body: Table
    private lateinit var scroller: ScrollPane
    private var state = GameSnapshot()
    private var navigation = GameNavigation()
    private var content = GameContentSnapshot()
    private var contentReturn = Page.HOME
    private var renderedContentPage: GamePage? = null
    private var page = Page.HOME
    private var mapReturn = Page.SINGLE
    private var settingsReturn = Page.HOME
    private var settingsGroup: GamePage? = null
    private var renderedSettingsGroup: GamePage? = null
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

    /**
     * 读取初始游戏与内容快照，建立皮肤、舞台和当前阶段的页面。
     *
     * @throws IllegalStateException 已附着舞台或界面已关闭
     */
    override fun attach(client: GameClient, host: UiHost) {
        check(stage == null && !closed) { "UI cannot be attached twice" }
        this.client = client
        this.host = host
        state = client.snapshot()
        content = (client as? GameContent)?.content() ?: GameContentSnapshot()
        navigation.synchronize(state)
        playerName = state.playerName
        skin = createSkin()
        stage = Stage(ScreenViewport().apply { unitsPerPixel = 1f / host.density.coerceIn(1f, 3f) })
        root = Table().apply {
            setFillParent(true)
            pad(layout.inset)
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

    /** 同步导航和房间选项，在游戏阶段变化时撤销指针焦点并切换页面。 */
    override fun onSnapshot(snapshot: GameSnapshot) {
        if (closed) return
        val nextContent = (client as? GameContent)?.content() ?: GameContentSnapshot()
        if (snapshot == state && nextContent == content) return
        content = nextContent
        val previous = state
        state = snapshot
        navigation.synchronize(snapshot)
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

    /** 更新提示、错误或加载进度，聊天记录仅保留最近 12 条。 */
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

    /** 按有效的窗口宽高更新舞台视口，并标记页面需要重新布局。 */
    override fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) stage?.viewport?.update(width, height, true)
        dirty = true
    }

    /** 必要时重建菜单并绘制舞台，单帧动画最多推进 0.1 秒。对局中、挂起或关闭后跳过。 */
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
    private fun openContent(next: GamePage) {
        if (page != Page.CONTENT) {
            contentReturn = page
            navigation = GameNavigation(if (state.phase == GamePhase.PAUSED) GamePage.PAUSE else GamePage.MAIN_MENU)
            navigation.synchronize(state)
        }
        navigation.open(next)
        open(Page.CONTENT)
    }
    private fun backContent() {
        if (navigation.back() && navigation.page != GamePage.MAIN_MENU && navigation.page != GamePage.PAUSE) {
            open(Page.CONTENT)
        } else open(contentReturn)
    }
    private fun showStatus(text: String, failed: Boolean = false) {
        status = text; error = failed; dirty = true
    }

    private fun rebuild() {
        // 网络快照与聊天可在按下和松开之间到达，原 Actor 需要先收到配对事件。
        if (pressedPointers.isNotEmpty()) return
        dirty = false
        // 同页快照或选项更新保留浏览位置；换页才回到顶部。
        val samePage = renderedPage == page && (page != Page.CONTENT || renderedContentPage == navigation.page) &&
            (page != Page.SETTINGS || renderedSettingsGroup == settingsGroup)
        val scrollY = if (samePage && ::scroller.isInitialized) scroller.scrollY else 0f
        val focusKey = if (samePage) buttons.getOrNull(focused)?.name else null
        renderedPage = page
        renderedContentPage = navigation.page
        renderedSettingsGroup = settingsGroup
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
            Page.SETTINGS -> settingsGroup?.title ?: "设置"
            Page.PAUSE -> "Paused"
            Page.CONNECTING -> "Connecting"
            Page.CONTENT -> navigation.page.title
            Page.CLOSED -> "Disconnected"
        }
        val home = page == Page.HOME
        root.add(theme.heading(title, home, skin!!)).height(theme.headingHeight(home))
            .growX().maxWidth(theme.contentWidth(home)).padBottom(12f).row()
        if (status.isNotBlank() || pending) {
            val notice = Label(if (status.isNotBlank()) status else "Please wait...", skin)
            notice.setWrap(true)
            if (error) notice.color = if (layout == GameUiLayout.HIG) Color.valueOf("B3261E") else Color.valueOf("FFB5B5")
            root.add(notice).growX().maxWidth(760f).padBottom(12f).row()
        }
        body = Table().apply { top(); defaults().growX().padBottom(layout.gap) }
        scroller = ScrollPane(body, skin).apply {
            setScrollingDisabled(true, false)
            setFadeScrollBars(false)
        }
        val shell = Table()
        val showNavigation = state.phase == GamePhase.MENU
        val sidebar = layout.usesSidebar(stage!!.viewport.worldWidth)
        val nav = if (showNavigation) navigationBar(sidebar) else null
        if (nav != null && sidebar) shell.add(nav).width(if (layout == GameUiLayout.FLUENT) 200f else 220f).growY().padRight(20f)
        if (nav != null && !sidebar && layout != GameUiLayout.HIG) root.add(nav).growX().maxWidth(theme.contentWidth(home)).padBottom(16f).row()
        shell.add(scroller).grow().minWidth(0f)
        root.add(shell).grow().maxWidth(theme.contentWidth(home)).row()
        if (nav != null && !sidebar && layout == GameUiLayout.HIG) root.add(nav).growX().padTop(12f)
        when (page) {
            Page.HOME -> {
                label("选择游戏模式，或继续你的指挥官生涯")
                button("单人游戏") { openContent(GamePage.SINGLE_PLAYER) }
                button("Create room") { open(Page.HOST) }
                button("Join server") { open(Page.JOIN) }
                button("服务器列表") { openContent(GamePage.SERVERS) }
                button("存档与回放") { openContent(GamePage.SAVES) }
                button("模组") { openContent(GamePage.MODS) }
                if (state.canResume) commandButton("Resume game", GameCommand.ResumeGame)
                button("Settings") { openSettings(page) }
                button("关于与扩展") { openContent(GamePage.ABOUT) }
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
            Page.CONTENT -> contentForm()
            Page.PAUSE -> {
                commandButton("Continue", GameCommand.ResumeGame)
                button("存档") { openContent(GamePage.SAVES) }
                button("Settings") { openSettings(page) }
                if (canReturnToRoom) button("Return to room", !pending) {
                    if (canReturnToRoom) submit(GameCommand.ReturnToRoom)
                }
                commandButton("Leave game", GameCommand.LeaveGame())
            }
            Page.CLOSED -> button("Exit") { host.requestExit() }
        }
        if (nav != null && !sidebar && layout == GameUiLayout.HIG) {
            val tabButtons = buttons.filter { it.name.startsWith("navigation-") }
            buttons.removeAll(tabButtons.toSet())
            buttons.addAll(tabButtons)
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

    private fun navigationBar(vertical: Boolean): Table = Table(skin).apply {
        top()
        val entries = listOf("游戏" to GamePage.SINGLE_PLAYER, "联机" to GamePage.MULTIPLAYER,
            "资料库" to GamePage.SAVES, "设置" to GamePage.SETTINGS)
        entries.forEach { (title, destination) ->
            val selected = when (destination) {
                GamePage.SETTINGS -> page == Page.SETTINGS || page == Page.CONTENT && navigation.page in setOf(GamePage.KEY_BINDINGS, GamePage.SETTINGS)
                GamePage.MULTIPLAYER -> page in setOf(Page.HOST, Page.JOIN, Page.ROOM) || page == Page.CONTENT && navigation.page in setOf(GamePage.MULTIPLAYER, GamePage.SERVERS)
                GamePage.SAVES -> page == Page.CONTENT && navigation.page in setOf(GamePage.SAVES, GamePage.REPLAYS, GamePage.MODS, GamePage.ABOUT, GamePage.PLUGINS)
                else -> page == Page.HOME || page == Page.SINGLE || page == Page.CONTENT && navigation.page in setOf(GamePage.SINGLE_PLAYER, GamePage.CAMPAIGN, GamePage.CHALLENGE, GamePage.SANDBOX)
            }
            val item = TextButton(title, skin).apply {
                name = "navigation-${destination.name}"
                isChecked = selected
                addListener(object : ChangeListener() {
                    override fun changed(event: ChangeEvent, actor: Actor) {
                        if (destination == GamePage.SETTINGS) openSettings(Page.HOME)
                        else openContent(destination)
                    }
                })
            }
            buttons.add(item)
            add(item).minWidth(0f).minHeight(48f).growX().pad(4f)
            if (vertical) row()
        }
    }

    private fun contentForm() {
        val target = navigation.page
        // 入口始终可见；缺失服务与真实空目录分开展示，避免误导为已支持。
        val reason = navigation.unavailableReason(target, state, content)
        if (reason != null) label(reason)
        when (target) {
            GamePage.SINGLE_PLAYER -> {
                label("从战役任务到自由沙盒，选择你的下一场战斗")
                button("战役") { openContent(GamePage.CAMPAIGN) }
                button("遭遇战 / 单人地图") { open(Page.SINGLE) }
                button("挑战") { openContent(GamePage.CHALLENGE) }
                button("沙盒") { openContent(GamePage.SANDBOX) }
            }
            GamePage.CAMPAIGN, GamePage.SKIRMISH, GamePage.CHALLENGE, GamePage.SANDBOX -> {
                val kind = GameContentSnapshot.ScenarioKind.valueOf(target.name)
                val scenarios = content.scenarios.filter { it.kind == kind }
                contentStatus(GameContentCapability.SCENARIOS, scenarios.isEmpty())
                scenarios.forEach { scenario ->
                    label(scenario.title + if (scenario.description.isBlank()) "" else "\n${scenario.description}")
                    scenario.unavailableReason?.let { label(it) }
                    contentButton("开始：${scenario.title}", GameContentRequest.StartScenario(scenario.id, difficulty), scenario.unavailableReason == null)
                }
            }
            GamePage.MULTIPLAYER -> {
                button("服务器列表") { openContent(GamePage.SERVERS) }
                button("直接加入服务器") { open(Page.JOIN) }
                button("创建房间") { open(Page.HOST) }
            }
            GamePage.SERVERS -> {
                contentButton("刷新服务器", GameContentRequest.RefreshServers)
                button("直接连接") { open(Page.JOIN) }
                contentStatus(GameContentCapability.SERVER_DIRECTORY, content.servers.isEmpty())
                content.servers.forEach { server ->
                    label("${server.title}  ${server.players}/${server.maxPlayers}\n${server.mapTitle}  ${server.version}")
                    server.unavailableReason?.let { label(it) }
                    button(if (server.passwordRequired) "输入密码并加入" else "加入 ${server.title}", !pending && server.unavailableReason == null) {
                        address = server.address
                        password = ""
                        open(Page.JOIN)
                    }
                }
            }
            GamePage.SAVES -> {
                button("回放") { openContent(GamePage.REPLAYS) }
                button("模组") { openContent(GamePage.MODS) }
                if (GameContentCapability.SAVE_GAME in content.capabilities) button("保存当前游戏", !pending) {
                    prompt("存档名称", "") { if (it.isBlank()) showStatus("存档名称不能为空", true) else requestContent(GameContentRequest.SaveGame(it.trim())) }
                }
                contentStatus(GameContentCapability.SAVES, content.saves.isEmpty())
                content.saves.forEach { save ->
                    label(save.title)
                    contentButton("读取 ${save.title}", GameContentRequest.LoadSave(save.id))
                    button("重命名", !pending && GameContentCapability.RENAME_SAVE in content.capabilities, "rename-${save.id}") {
                        prompt("新存档名称", save.title) { if (it.isBlank()) showStatus("存档名称不能为空", true) else requestContent(GameContentRequest.RenameSave(save.id, it.trim())) }
                    }
                    contentButton("删除 ${save.title}", GameContentRequest.DeleteSave(save.id), confirmation = save.title)
                }
            }
            GamePage.REPLAYS -> {
                contentStatus(GameContentCapability.REPLAYS, content.replays.isEmpty())
                content.replays.forEach { replay ->
                    label(replay.title)
                    replay.unavailableReason?.let { label(it) }
                    contentButton("播放 ${replay.title}", GameContentRequest.PlayReplay(replay.id), replay.unavailableReason == null)
                    contentButton("删除 ${replay.title}", GameContentRequest.DeleteReplay(replay.id), confirmation = replay.title)
                }
            }
            GamePage.MODS -> {
                contentStatus(GameContentCapability.MODS, content.mods.isEmpty())
                content.mods.forEach { mod ->
                    label("${mod.title}\n${mod.description}\n${if (mod.loaded) "已加载" else "未加载"}${if (mod.requiresReload) " · 需要重新加载" else ""}")
                    mod.error?.let { label(it) }
                    contentButton(if (mod.enabled) "停用 ${mod.title}" else "启用 ${mod.title}", GameContentRequest.SetModEnabled(mod.id, !mod.enabled))
                }
                contentButton("重新加载模组", GameContentRequest.ReloadMods)
            }
            GamePage.KEY_BINDINGS -> {
                contentStatus(GameContentCapability.KEY_BINDINGS, content.keyBindings.isEmpty())
                content.keyBindings.forEach { binding -> binding.slots.forEachIndexed { slot, stroke ->
                    button("${binding.title} ${slot + 1}: ${GameUiKeyBinding.format(stroke)}", !pending && GameContentCapability.CHANGE_KEY_BINDINGS in content.capabilities, "binding-${binding.id}-$slot") {
                        prompt("按键，例如 CTRL+A；留空取消绑定", stroke?.let { GameUiKeyBinding.format(it) }.orEmpty()) { raw ->
                            val parsed = try { if (raw.isBlank()) null else GameUiKeyBinding.parse(raw) } catch (failure: IllegalArgumentException) {
                                showStatus(failure.message ?: "按键格式错误", true)
                                return@prompt
                            }
                            requestContent(GameContentRequest.BindKey(binding.id, slot, parsed))
                        }
                    }
                } }
                contentButton("恢复默认按键", GameContentRequest.ResetKeyBindings, confirmation = "RESET")
            }
            GamePage.ABOUT -> {
                content.about?.let { about ->
                    label("${about.title} ${about.version}\n${about.text}")
                    about.links.forEach { (title, url) -> button("打开 $title") { openAboutLink(url) } }
                }
                button("插件扩展") { openContent(GamePage.PLUGINS) }
            }
            GamePage.PLUGINS -> {
                contentStatus(GameContentCapability.PLUGIN_PAGES, content.pluginPages.isEmpty())
                content.pluginPages.forEach { plugin ->
                    label("${plugin.title}\n${plugin.text}")
                    plugin.actions.forEach { action ->
                        action.unavailableReason?.let { label(it) }
                        contentButton(action.title, GameContentRequest.InvokePluginAction(plugin.pluginId, plugin.id, action.id), action.unavailableReason == null)
                    }
                }
            }
            else -> label("请从主菜单选择页面")
        }
        button("返回") { backContent() }
    }

    private fun contentStatus(capability: GameContentCapability, empty: Boolean) {
        when {
            capability in content.loading -> label("正在加载…")
            content.errors[capability] != null -> label(content.errors.getValue(capability))
            capability in content.capabilities && empty -> label("当前目录中没有条目")
        }
    }

    private fun contentButton(text: String, request: GameContentRequest, enabled: Boolean = true, confirmation: String? = null) {
        val supported = request.capability in content.capabilities
        button(text, enabled && supported && !pending, "content-$request") {
            if (confirmation == null) requestContent(request)
            else prompt("此操作无法撤销，输入 $confirmation 确认", "") {
                if (it == confirmation) requestContent(request) else showStatus("已取消操作")
            }
        }
        if (!supported) label("当前宿主不支持此操作")
    }

    private fun requestContent(request: GameContentRequest) {
        if (closed || pending) return
        val service = client as? GameContent ?: run { showStatus("当前宿主不提供内容服务", true); return }
        if (request.capability !in service.content().capabilities) { showStatus("当前宿主不支持此操作", true); return }
        val generation = ++commandGeneration
        pending = true
        showStatus("正在处理…")
        service.request(request) { result -> host.post(Runnable {
            if (!closed && generation == commandGeneration) {
                pending = false
                content = service.content()
                when (result) {
                    GameContentResult.Success -> showStatus("操作已完成")
                    is GameContentResult.Rejected -> showStatus(result.reason, true)
                }
            }
        }) }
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

    private fun openSettings(origin: Page) {
        settingsReturn = origin
        settingsGroup = null
        open(Page.SETTINGS)
    }

    private fun backSettings() {
        if (settingsGroup == null) open(settingsReturn)
        else { settingsGroup = null; open(Page.SETTINGS) }
    }

    // DTO 保留宿主设置键；仅在展示层归类，扩展设置仍可从高级页访问。
    private fun settingPage(id: String): GamePage = when (id) {
        "masterVolume", "musicVolume", "gameVolume", "enableSounds" -> GamePage.AUDIO
        "renderVsync", "showFps", "showUnitWaypoints", "showHp", "showUnitIcons", "renderDoubleScale",
        "renderClouds", "shaderEffects", "teamShaders" -> GamePage.GRAPHICS
        "mouseSupport", "keyboardSupport", "scrollSpeed", "quickRally", "doubleClickToAttackMove",
        "showZoomButton", "smartSelection_v2" -> GamePage.CONTROLS
        "aiDifficulty", "autosaving", "showSelectedUnitsList", "useMinimapAllyColors", "showWarLogOnScreen",
        "showChatAndPingShortcuts", "showMapPingsOnBattlefield", "showMapPingsOnMinimap", "showPlayerChatInGame" -> GamePage.GAMEPLAY
        else -> GamePage.ADVANCED
    }

    private fun openAboutLink(url: String) {
        val uri = try { java.net.URI.create(url) } catch (_: IllegalArgumentException) {
            showStatus("链接地址无效", true)
            return
        }
        // 内容来自插件，网页链接不能启动文件或自定义协议处理器。
        if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank()) {
            showStatus("仅支持有效的 HTTP 或 HTTPS 网页链接", true)
            return
        }
        if (!Gdx.net.openURI(uri.toASCIIString())) showStatus("无法打开浏览器，请检查系统的默认浏览器", true)
    }

    private fun settingsForm() {
        val group = settingsGroup
        if (group == null) {
            listOf(GamePage.GRAPHICS, GamePage.AUDIO, GamePage.GAMEPLAY, GamePage.CONTROLS, GamePage.ADVANCED).forEach { category ->
                button(category.title) { settingsGroup = category; open(Page.SETTINGS) }
            }
            if (settingEdits.isNotEmpty()) label("有 ${settingEdits.size} 项未保存；进入分类页保存设置")
            button("返回") { backSettings() }
            return
        }
        if (group == GamePage.CONTROLS) button("按键绑定") { openContent(GamePage.KEY_BINDINGS) }
        val settings = state.settings.filter { settingPage(it.id) == group }
        if (settings.isEmpty()) label("当前宿主未提供此分类的设置")
        settings.forEach { setting ->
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
            val submitted = settingEdits.toMap()
            submit(GameCommand.ApplySettings(submitted)) {
                submitted.forEach { (id, value) -> if (settingEdits[id] == value) settingEdits.remove(id) }
            }
        }
        button("返回设置分类") { backSettings() }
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
        if (layout == GameUiLayout.HIG || layout == GameUiLayout.FLUENT) button.label.setAlignment(com.badlogic.gdx.utils.Align.left)
        body.add(button).minHeight(layout.itemHeight).row()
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

    /** 菜单接管导航和舞台输入，对局中仅拦截返回与 Escape 键。挂起或关闭后返回 false。 */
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
                Page.SETTINGS -> backSettings()
                Page.MAPS -> open(mapReturn)
                Page.CONTENT -> backContent()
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
        if (button.parent === body) scroller.scrollTo(button.x, button.y, button.width, button.height)
        scroller.updateVisualScroll()
    }

    private fun cancelPointers() { stage?.cancelTouchFocus(); pressedPointers.clear() }
    /** 挂起界面并取消现有触摸焦点，避免恢复后触发旧点击。 */
    override fun pause() { suspended = true; cancelPointers() }
    /** 恢复界面处理并请求重建当前页面。 */
    override fun resume() { suspended = false; dirty = true }
    /** 按顺序释放舞台、皮肤和字体生成器，重复关闭无效。 */
    override fun close() {
        if (closed) return
        closed = true
        try { stage?.dispose() } finally {
            stage = null
            try { skin?.dispose() } finally { skin = null; generator?.dispose(); generator = null }
        }
    }
}
