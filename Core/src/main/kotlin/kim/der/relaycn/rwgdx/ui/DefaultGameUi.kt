package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.scenes.scene2d.utils.Drawable
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Scaling
import com.badlogic.gdx.utils.viewport.ScreenViewport
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.graphics.GameFonts
import kim.der.relaycn.rwgdx.host.PasswordInput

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
    private var connectionReturn = Page.HOME
    private var renderedContentPage: GamePage? = null
    private var page = Page.HOME
    private var pageGeneration = 0L
    private var mapReturn = Page.SINGLE
    private var settingsReturn = Page.HOME
    private var settingsGroup: GamePage? = null
    private var renderedSettingsGroup: GamePage? = null
    private var dirty = true
    private var closed = false
    private var suspended = false
    private var pending = false
    private var refreshingServers = false
    private var status = ""
    private var error = false
    private var playerName = "Player"
    private var address = ""
    private var password = ""
    private var publicRoom = false
    private var useMods = true
    private var singleMap = ""
    private val skirmish = SkirmishSelection()
    private val sandbox by lazy { SkirmishSelection(content.sandboxDefaults) }
    private var difficulty = 0
    private var roomOptions = RoomOptions()
    private var chatDraft = ""
    private var teamChat = false
    private val messages = ArrayDeque<String>()
    private val settingEdits = linkedMapOf<String, String>()
    private val buttons = mutableListOf<TextButton>()
    private val wide get() = layout.pairsActions(stage!!.viewport.worldWidth)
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
        difficulty = state.settings.find { it.id == "aiDifficulty" }?.value?.toIntOrNull() ?: 0
        skin = createSkin()
        stage = Stage(ScreenViewport().apply { unitsPerPixel = 1f / host.density.coerceIn(1f, 3f) })
        root = Table().apply {
            setFillParent(true)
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
                // 使用较高分辨率的字形，共用一份字库渲染标题和正文。
                size = theme.fontSize * 2
                minFilter = Texture.TextureFilter.Linear
                magFilter = Texture.TextureFilter.Linear
                incremental = true
                characters = FreeTypeFontGenerator.DEFAULT_CHARS
            })
        }
        font.data.setScale(0.5f)
        font.setUseIntegerPositions(false)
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
        val normal = result.get(TextButton.TextButtonStyle::class.java)
        result.add("primary", TextButton.TextButtonStyle(normal).apply {
            up = normal.checked
            fontColor = normal.checkedFontColor ?: normal.fontColor
            over = normal.checkedFocused ?: up
            down = over
            focused = over
        })
        result.add("navigation", TextButton.TextButtonStyle(normal).apply {
            up = null
            if (layout == GameUiLayout.FLUENT) {
                checked = normal.over
                checkedFontColor = normal.fontColor
                checkedFocused = normal.focused
                checkedDown = normal.down
            }
        })
        result.add("link", TextButton.TextButtonStyle(normal).apply {
            up = null
            fontColor = result.optional("accent", Color::class.java) ?: normal.fontColor
        })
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
        // 连接是表单的临时状态，失败或取消后保留服务器列表的返回历史。
        val retry = previous.phase == GamePhase.CONNECTING && snapshot.phase == GamePhase.MENU
        if (snapshot.phase != GamePhase.CONNECTING && !retry) navigation.synchronize(snapshot)
        // 业务阶段只能由快照推进，提交 Host/Join/Start 不会提前跳页。
        if (previous.phase != snapshot.phase) {
            open(if (retry) Page.JOIN else phasePage(snapshot.phase))
        }
        if (previous.room != null && snapshot.room == null) {
            messages.clear()
            chatDraft = ""
            teamChat = false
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
                if (state.room == null) return
                messages.addLast("${if (event.teamOnly) "[队伍] " else ""}${event.playerName}　${event.message}")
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

    private fun open(next: Page) {
        cancelPointers()
        if ((next == Page.HOST || next == Page.JOIN) && page != Page.CONNECTING) connectionReturn = page
        // 返回时导航历史已出栈，只有入房失败需要跨页保留错误。
        if (!(page == Page.CONNECTING && next == Page.JOIN && error)) showStatus("")
        pageGeneration++
        password = ""
        page = next
        dirty = true
        focused = -1
    }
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
            Page.SINGLE -> "遭遇战"
            Page.HOST -> "创建房间"
            Page.JOIN -> "直接加入"
            Page.ROOM -> "对战房间"
            Page.MAPS -> "选择地图"
            Page.SETTINGS -> settingsGroup?.title ?: "设置"
            Page.PAUSE -> "游戏暂停"
            Page.CONNECTING -> "正在连接"
            Page.CONTENT -> navigation.page.title
            Page.CLOSED -> "已断开连接"
        }
        val home = page == Page.HOME
        val viewport = stage!!.viewport
        val compact = viewport.worldHeight < 500f || viewport.worldWidth < 480f
        root.pad(if (compact) 12f else layout.inset)
        val header = Table()
        header.add(theme.heading(title, home, skin!!)).minWidth(0f).growX()
        if (home && viewport.worldWidth >= 480f) {
            header.add(caption(playerName)).maxWidth(200f).right()
        }
        root.add(header).height(if (compact) 44f else theme.headingHeight(home))
            .growX().maxWidth(theme.contentWidth(home)).padBottom(if (compact) 4f else 12f).row()
        if (status.isNotBlank() || pending) {
            val notice = Label(if (status.isNotBlank()) status else "正在处理…", skin)
            notice.setWrap(true)
            if (error) notice.color = if (layout == GameUiLayout.HIG) Color.valueOf("B3261E") else Color.valueOf("FFB5B5")
            root.add(notice).growX().maxWidth(760f).padBottom(12f).row()
        }
        body = Table().apply { top(); padRight(6f); defaults().minWidth(0f).growX().padBottom(layout.gap) }
        scroller = ScrollPane(body, skin).apply {
            setScrollingDisabled(true, false)
            setFadeScrollBars(false)
        }
        val shell = Table()
        val showNavigation = state.phase == GamePhase.MENU && !(pending && (page == Page.HOST || page == Page.JOIN))
        val sidebar = layout.usesSidebar(viewport.worldWidth) && viewport.worldHeight >= 360f
        val nav = if (showNavigation) navigationBar(sidebar) else null
        if (nav != null && sidebar) shell.add(nav).width(layout.sidebarWidth).growY().padRight(layout.sidebarGap)
        if (nav != null && !sidebar && layout != GameUiLayout.HIG) root.add(nav).growX().maxWidth(theme.contentWidth(home)).padBottom(if (compact) 6f else 16f).row()
        shell.add(scroller).grow().minSize(0f)
        root.add(shell).grow().minSize(0f).maxWidth(theme.contentWidth(home)).row()
        if (nav != null && !sidebar && layout == GameUiLayout.HIG) root.add(nav).growX().padTop(8f)
        when (page) {
            Page.HOME -> homeForm()
            Page.SINGLE -> {
                val selected = skirmishMaps.firstOrNull { it.id == singleMap } ?: skirmishMaps.firstOrNull()
                singleMap = selected?.id.orEmpty()
                field("地图", selected?.title ?: "没有可用地图") { mapReturn = page; open(Page.MAPS) }
                difficultyField()
                skirmishFields(skirmish)
                commandButton("开始游戏", GameCommand.StartSinglePlayer(singleMap, difficulty, skirmish.options), singleMap.isNotBlank())
                button("返回", style = "link") { open(Page.CONTENT) }
            }
            Page.HOST, Page.JOIN -> connectionForm()
            Page.CONNECTING -> {
                label("正在等待服务器响应…")
                button("取消连接") { submit(GameCommand.CancelJoin, allowWhilePending = true) }
            }
            Page.ROOM -> roomForm()
            Page.MAPS -> {
                // Client 通过当前阶段的快照提供候选地图。
                val maps = if (mapReturn == Page.ROOM) state.maps else skirmishMaps
                if (maps.isEmpty()) label("没有可用地图")
                maps.forEach { map -> button(map.title, key = map.id) {
                    if (state.maps.none { it.id == map.id }) return@button
                    if (mapReturn == Page.ROOM) {
                        if (lobby?.localIsHost != true) return@button
                        roomOptions = roomOptions.copy(mapId = map.id)
                    } else singleMap = map.id
                    open(mapReturn)
                } }
                button("返回", style = "link") { open(mapReturn) }
            }
            Page.SETTINGS -> settingsForm()
            Page.CONTENT -> contentForm()
            Page.PAUSE -> {
                commandButton("继续游戏", GameCommand.ResumeGame)
                button("存档") { openContent(GamePage.SAVES) }
                button("设置") { openSettings(page) }
                if (canReturnToRoom) button("返回房间", !pending) {
                    if (canReturnToRoom) submit(GameCommand.ReturnToRoom)
                }
                button("离开对局", !pending, style = "link") { submit(GameCommand.LeaveGame()) }
            }
            Page.CLOSED -> button("退出游戏") { host.requestExit() }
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
        focused = buttons.indexOfFirst { it.name == focusKey && !it.isDisabled }
        stage?.keyboardFocus = buttons.getOrNull(focused)
    }

    private val skirmishMaps get() = state.maps.filter { it.id.startsWith("maps/skirmish/") }

    private fun homeForm() {
        if (state.canResume) commandButton("继续游戏", GameCommand.ResumeGame)
        val hero = Table(skin).apply {
            if (skin.has("panel", Drawable::class.java)) background = skin.getDrawable("panel")
            pad(if (wide) 24f else 16f)
        }
        val single = Table().apply { defaults().left().minWidth(0f) }
        single.add(Label("单人游戏", skin).apply { setFontScale(0.74f) }).growX().row()
        single.add(caption("战役、遭遇战、挑战与沙盒")).growX().pad(6f, 0f, 18f, 0f).row()
        single.add(action("选择模式", style = "primary") { openContent(GamePage.SINGLE_PLAYER) })
            .width(if (wide) 168f else 132f).height(48f)
        hero.add(single).growX().minWidth(0f)
        if (wide) {
            // 只从本地遭遇战目录读取预览，纹理跟随皮肤释放。
            val selected = skirmishMaps.firstOrNull { it.id == singleMap } ?: skirmishMaps.firstOrNull()
            if (selected != null) {
                val quick = action(selected.title) {
                    openContent(GamePage.SINGLE_PLAYER)
                    open(Page.SINGLE)
                }
                quick.label.setAlignment(Align.left)
                quick.clearChildren()
                val description = Table()
                description.add(quick.label).minWidth(0f).growX().row()
                description.add(caption("遭遇战")).left().padTop(6f)
                quick.add(description).minWidth(0f).growX()
                val map = selected.id.removeSuffix(".tmx") + "_map.png"
                if (".." !in map && '\\' !in map) {
                    val source = Gdx.files.internal(if (Gdx.app.type == com.badlogic.gdx.Application.ApplicationType.Desktop) "assets/$map" else map)
                    if (source.exists()) {
                        val texture = skin!!.optional(map, Texture::class.java) ?: Texture(source).also {
                            it.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
                            skin!!.add(map, it)
                        }
                        quick.add(Image(texture).apply { setScaling(Scaling.fit) }).size(88f).padLeft(10f)
                    }
                }
                hero.add(quick).width(284f).padLeft(12f).growY()
            }
        }
        body.add(hero).row()
        section("多人游戏")
        pair(action("创建房间") { open(Page.HOST) }, action("直接加入") { open(Page.JOIN) })
        section("资料库")
        pair(action("存档与回放") { openContent(GamePage.SAVES) }, action("模组") { openContent(GamePage.MODS) })
        val footer = Table()
        footer.add(action("关于与扩展", style = "link") { openContent(GamePage.ABOUT) }).size(128f, 48f).left()
        footer.add(action("退出游戏", style = "link") { host.requestExit() }).size(112f, 48f).expandX().right()
        body.add(footer).padTop(8f).row()
    }

    private fun pair(first: TextButton, second: TextButton) {
        if (wide) {
            val row = Table()
            row.defaults().grow().minWidth(0f).minHeight(layout.itemHeight).uniformX()
            row.add(first).padRight(6f)
            row.add(second).padLeft(6f)
            body.add(row).row()
        } else {
            body.add(first).minHeight(layout.itemHeight).row()
            body.add(second).minHeight(layout.itemHeight).row()
        }
    }

    private fun navigationBar(vertical: Boolean): Table = Table(skin).apply {
        top()
        if (skin.has("rail", Drawable::class.java)) background = skin.getDrawable("rail")
        pad(if (vertical) 10f else 3f)
        val entries = listOf("游戏" to GamePage.MAIN_MENU, "联机" to GamePage.MULTIPLAYER,
            "资料库" to GamePage.SAVES, "设置" to GamePage.SETTINGS)
        entries.forEach { (title, destination) ->
            val selected = when (destination) {
                GamePage.SETTINGS -> page == Page.SETTINGS || page == Page.CONTENT && navigation.page in setOf(GamePage.KEY_BINDINGS, GamePage.SETTINGS)
                GamePage.MULTIPLAYER -> page in setOf(Page.HOST, Page.JOIN, Page.ROOM) || page == Page.CONTENT && navigation.page in setOf(GamePage.MULTIPLAYER, GamePage.SERVERS)
                GamePage.SAVES -> page == Page.CONTENT && navigation.page in setOf(GamePage.SAVES, GamePage.REPLAYS, GamePage.MODS, GamePage.ABOUT, GamePage.PLUGINS)
                else -> page == Page.HOME || page == Page.SINGLE || page == Page.MAPS || page == Page.CONTENT && navigation.page in setOf(GamePage.SINGLE_PLAYER, GamePage.CAMPAIGN, GamePage.CHALLENGE, GamePage.SANDBOX)
            }
            val item = action(title, key = "navigation-${destination.name}", style = "navigation", selected = selected) {
                when (destination) {
                    GamePage.MAIN_MENU -> open(Page.HOME)
                    GamePage.SETTINGS -> openSettings(Page.HOME)
                    else -> { page = Page.HOME; openContent(destination) }
                }
            }
            item.pad(0f, if (vertical) 16f else 2f, 0f, if (vertical) 16f else 2f)
            item.label.setAlignment(if (vertical) Align.left else Align.center)
            if (selected && layout == GameUiLayout.FLUENT) {
                val mark = Image(skin.newDrawable("pixel", skin.getColor("accent")))
                if (vertical) {
                    item.clearChildren()
                    item.padLeft(4f)
                    item.add(mark).size(4f, 22f).padRight(8f)
                    item.add(item.label).minWidth(0f).growX()
                }
                else { item.row(); item.add(mark).size(32f, 3f) }
            }
            add(item).minWidth(0f).minHeight(48f).growX().uniformX().pad(2f)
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
                section("选择模式")
                pair(action("战役") { openContent(GamePage.CAMPAIGN) }, action("遭遇战") { open(Page.SINGLE) })
                pair(action("挑战") { openContent(GamePage.CHALLENGE) }, action("沙盒") { openContent(GamePage.SANDBOX) })
            }
            GamePage.CAMPAIGN, GamePage.SKIRMISH, GamePage.CHALLENGE, GamePage.SANDBOX -> {
                val kind = GameContentSnapshot.ScenarioKind.valueOf(target.name)
                val scenarios = content.scenarios.filter { it.kind == kind }
                val selection = when (target) {
                    GamePage.SKIRMISH -> skirmish
                    GamePage.SANDBOX -> sandbox
                    else -> null
                }
                contentStatus(GameContentCapability.SCENARIOS, scenarios.isEmpty())
                if (scenarios.isNotEmpty()) {
                    difficultyField()
                    selection?.let(::skirmishFields)
                    section("选择地图　${scenarios.size}")
                }
                scenarios.forEach { scenario ->
                    if (scenario.description.isNotBlank()) label(scenario.description)
                    scenario.unavailableReason?.let { label(it) }
                    contentButton(scenario.title, GameContentRequest.StartScenario(scenario.id, difficulty, selection?.options), scenario.unavailableReason == null)
                }
            }
            GamePage.MULTIPLAYER -> {
                pair(action("创建房间", style = "primary") { open(Page.HOST) }, action("直接加入") { open(Page.JOIN) })
                button("服务器列表") { openContent(GamePage.SERVERS) }
            }
            GamePage.SERVERS -> {
                contentButton("刷新服务器", GameContentRequest.RefreshServers, !refreshingServers)
                button("直接连接") { open(Page.JOIN) }
                contentStatus(GameContentCapability.SERVER_DIRECTORY, content.servers.isEmpty())
                content.servers.forEach { server ->
                    label("${server.title}  ${server.players}/${server.maxPlayers}\n${server.mapTitle}  ${server.version}")
                    server.unavailableReason?.let { label(it) }
                    button(if (server.passwordRequired) "输入密码并加入" else "加入 ${server.title}", !pending && server.unavailableReason == null) {
                        address = server.address
                        if (server.passwordRequired || playerName.isBlank()) open(Page.JOIN)
                        else submit(GameCommand.JoinServer(address, playerName.trim()))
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
        button("返回", style = "link") { backContent() }
    }

    private fun contentStatus(capability: GameContentCapability, empty: Boolean) {
        if (capability == GameContentCapability.SERVER_DIRECTORY && status.isNotBlank() &&
            (refreshingServers || status == content.errors[capability])) return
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
        if (request == GameContentRequest.RefreshServers) {
            // 目录请求可以和手动直连并行，不占用游戏命令的等待状态。
            if (refreshingServers) return
            refreshingServers = true
            val pageAtRequest = pageGeneration
            showStatus("正在刷新服务器列表…")
            service.request(request) { result -> host.post(Runnable {
                if (closed) return@Runnable
                refreshingServers = false
                content = service.content()
                dirty = true
                if (pageAtRequest == pageGeneration) {
                    if (result is GameContentResult.Rejected) showStatus(result.reason, true) else showStatus("")
                }
            }) }
            return
        }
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
        section("连接信息")
        edit("玩家名称", playerName) { value ->
            if (value.isBlank()) showStatus("玩家名称不能为空", true) else playerName = value.trim()
        }
        if (page == Page.JOIN) edit("服务器地址", address) {
            if (address != it.trim()) password = ""
            address = it.trim()
        }
        field("房间密码", if (password.isEmpty()) "未设置" else "******") {
            prompt(PasswordInput.ROOM, "") { password = it }
        }
        if (page == Page.HOST) {
            section("房间选项")
            toggle("公开房间", publicRoom) { publicRoom = it }
            toggle("使用已启用的模组", useMods) { useMods = it }
            commandButton("创建房间", GameCommand.HostRoom(playerName.trim(), password.takeIf { it.isNotEmpty() }, publicRoom, useMods), playerName.isNotBlank())
        } else {
            commandButton("加入游戏", GameCommand.JoinServer(address, playerName.trim(), password.takeIf { it.isNotEmpty() }), address.isNotBlank() && playerName.isNotBlank())
        }
        button("返回", !pending, style = "link") { open(connectionReturn) }
    }

    private fun roomForm() {
        val room = state.room ?: run { label("正在获取房间信息…"); return }
        section(when {
            room.localIsHost -> "玩家　·　你是房主"
            room.canStart -> "玩家　·　你可以开始游戏"
            else -> "玩家　·　等待房主开始游戏"
        })
        room.players.forEach { player ->
            label("${player.name}${if (player.local) "（我）" else ""}　${if (player.spectator) "观战" else "队伍 ${player.team + 1}"}")
            if (canChangeTeam(player)) {
                val teamAction = if (player.spectator) "加入队伍" else "更换队伍"
                if (player.spectator) button(teamAction, !pending, "team-${player.id}") { promptForTeam(player) }
                else pair(
                    action(teamAction, !pending, "team-${player.id}") { promptForTeam(player) },
                    action("转为观战", !pending, "spectate-${player.id}") {
                        if (canChangeTeam(player)) submit(GameCommand.SetPlayerTeam(player.id, player.team, spectator = true))
                    }
                )
            }
            if (canKick(player)) button("移除 ${player.name}", !pending, "kick-${player.id}", "link") {
                if (canKick(player)) submit(GameCommand.KickPlayer(player.id))
            }
        }
        section("游戏规则")
        if (room.localIsHost) {
            field("地图", state.maps.firstOrNull { it.id == roomOptions.mapId }?.title ?: roomOptions.mapId) {
                if (lobby?.localIsHost == true) { mapReturn = Page.ROOM; open(Page.MAPS) }
            }
            preset("初始资金", listOf("默认", "0", "1 000", "2 000", "5 000", "10 000", "50 000", "100 000", "200 000"), roomOptions.startingCredits) {
                roomOptions = roomOptions.copy(startingCredits = it)
            }
            edit("收入倍率", roomOptions.incomeMultiplier.toString()) { raw ->
                val income = raw.toFloatOrNull()
                if (income == null || !income.isFinite() || income <= 0) showStatus("收入倍率必须为正数", true)
                else roomOptions = roomOptions.copy(incomeMultiplier = income)
            }
            preset("战争迷雾", listOf("无迷雾", "基础迷雾", "视野迷雾"), roomOptions.fog) { roomOptions = roomOptions.copy(fog = it) }
            preset("初始单位", listOf("标准", "小型部队", "三名工程师", "仅工程师", "实验型蜘蛛"), roomOptions.startingUnits, 1) {
                roomOptions = roomOptions.copy(startingUnits = it)
            }
            difficultyField()
            toggle("禁止核武", roomOptions.noNukes) { roomOptions = roomOptions.copy(noNukes = it) }
            toggle("共享控制", roomOptions.sharedControl) { roomOptions = roomOptions.copy(sharedControl = it) }
            button("应用房间设置", !pending && roomOptions != room.options) { applyRoomOptions() }
        } else label("地图　${state.maps.firstOrNull { it.id == room.options.mapId }?.title ?: room.options.mapId}")
        if (room.canStart) button("开始游戏", canStartRoom && !pending, style = "primary") {
            if (canStartRoom) submit(GameCommand.StartGame)
        }
        section("聊天")
        messages.forEach { label(it) }
        edit("消息", chatDraft) { chatDraft = it }
        toggle("仅发送给队友", teamChat) { teamChat = it }
        button("发送消息", !pending && chatDraft.isNotBlank()) {
            submit(GameCommand.SendChat(chatDraft.trim(), teamChat)) { chatDraft = "" }
        }
        button("离开房间", !pending, style = "link") { submit(GameCommand.LeaveGame()) }
    }

    // 代理房主的控制权通过开局权限体现。成员可以向服务器申请调整自己。
    private fun canChangeTeam(player: PlayerSnapshot) =
        lobby?.let { player in it.players && (player.local || it.localIsHost || it.canStart) } == true

    private fun canKick(player: PlayerSnapshot) =
        !player.local && lobby?.let { it.localIsHost && player in it.players } == true

    private fun promptForTeam(player: PlayerSnapshot) {
        if (!canChangeTeam(player)) return
        prompt("队伍编号（1 到 10）", (player.team.coerceAtLeast(0) + 1).toString()) { raw ->
            if (!canChangeTeam(player)) return@prompt
            val team = raw.trim().toIntOrNull()
            if (team == null || team !in 1..10) showStatus("请输入 1 到 10 之间的队伍编号", true)
            else submit(GameCommand.SetPlayerTeam(player.id, team - 1))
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
                val count = state.settings.count { settingPage(it.id) == category }
                field(category.title, "$count 项") { settingsGroup = category; open(Page.SETTINGS) }
            }
            if (settingEdits.isNotEmpty()) label("有 ${settingEdits.size} 项未保存；进入分类页保存设置")
            button("返回", style = "link") { backSettings() }
            return
        }
        if (group == GamePage.CONTROLS) button("按键绑定") { openContent(GamePage.KEY_BINDINGS) }
        val settings = state.settings.filter { settingPage(it.id) == group }
        if (settings.isEmpty()) label("当前宿主未提供此分类的设置")
        settings.forEach { setting ->
            val value = settingEdits[setting.id] ?: setting.value
            when (setting.kind) {
                SettingKind.BOOLEAN -> toggle(setting.title, value.equals("true", true)) { settingEdits[setting.id] = it.toString() }
                SettingKind.CHOICE -> field(setting.title, value, setting.choices.isNotEmpty(), key = setting.id) {
                    settingEdits[setting.id] = setting.choices[(setting.choices.indexOf(value) + 1) % setting.choices.size]
                    dirty = true
                }
                else -> edit(setting.title, value) { raw ->
                    if (setting.kind == SettingKind.NUMBER && raw.toDoubleOrNull()?.isFinite() != true) showStatus("${setting.title}需要输入数字", true)
                    else settingEdits[setting.id] = raw
                }
            }
        }
        button("保存设置", !pending && settingEdits.isNotEmpty(), style = "primary") {
            val submitted = settingEdits.toMap()
            submit(GameCommand.ApplySettings(submitted)) {
                submitted.forEach { (id, value) -> if (settingEdits[id] == value) settingEdits.remove(id) }
            }
        }
        button("返回设置分类", style = "link") { backSettings() }
    }

    private fun label(text: String) {
        body.add(Label(text, skin).apply { setWrap(true) }).minHeight(28f).row()
    }

    private fun caption(text: String) = Label(text, Label.LabelStyle(skin!!.getFont("default-font"), Color.WHITE)).apply {
        setFontScale(0.43f)
        setEllipsis(true)
        color = skin!!.optional("secondary", Color::class.java) ?: skin!!.get(Label.LabelStyle::class.java).fontColor
    }

    private fun section(text: String) {
        val heading = caption(text)
        skin!!.optional("accent", Color::class.java)?.let { heading.color = it }
        body.add(heading).pad(14f, 6f, 8f, 0f).minHeight(24f).row()
    }

    private fun action(text: String, enabled: Boolean = true, key: String = text,
                       style: String = "default", selected: Boolean = false, run: () -> Unit): TextButton {
        val button = TextButton(text, skin, style).apply {
            name = key
            isDisabled = !enabled
            isChecked = selected
            label.setWrap(true)
            labelCell.minWidth(0f).growX()
            if (style == "default" && layout != GameUiLayout.MATERIAL) label.setAlignment(Align.left)
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent, actor: Actor) {
                    // 导航和开关均由页面状态驱动，普通按钮点击后也不能保持选中。
                    event.cancel()
                    if (enabled) run()
                }
            })
        }
        buttons.add(button)
        return button
    }

    private fun button(text: String, enabled: Boolean = true, key: String = text, style: String = "default", run: () -> Unit) {
        body.add(action(text, enabled, key, style, run = run)).minHeight(layout.itemHeight).row()
    }

    private fun commandButton(text: String, command: GameCommand, enabled: Boolean = true) =
        button(text, enabled && !pending, style = "primary") { submit(command) }

    private fun field(title: String, value: String, enabled: Boolean = true, key: String = title, run: () -> Unit) {
        val row = action(title, enabled, key, run = run)
        row.label.setAlignment(Align.left)
        val detail = caption(value.ifEmpty { "点击填写" }).apply { setAlignment(Align.right) }
        row.add(detail).minWidth(0f).maxWidth(if (wide) 340f else 124f).padLeft(12f)
        body.add(row).minHeight(layout.itemHeight).row()
    }

    private fun edit(title: String, value: String, changed: (String) -> Unit) =
        field(title, value) { prompt(title, value, changed) }

    private fun toggle(title: String, value: Boolean, changed: (Boolean) -> Unit) {
        val row = action(title) { changed(!value); dirty = true }
        row.label.setAlignment(Align.left)
        val style = row.style
        val track = Table(skin).apply {
            background = if (value) style.checked else skin.optional("off", Drawable::class.java) ?: style.focused
            pad(4f)
            val thumb = if (skin.has("thumb", Drawable::class.java)) "thumb" else "pixel"
            val knob = Image(skin.newDrawable(thumb, if (value) style.checkedFontColor ?: style.fontColor else style.fontColor))
            add(knob).size(17f).expandX().align(if (value) Align.right else Align.left)
        }
        row.add(caption(if (value) "开" else "关")).pad(0f, 10f, 0f, 8f)
        row.add(track).size(46f, 26f)
        body.add(row).minHeight(layout.itemHeight).row()
    }

    private fun preset(title: String, values: List<String>, value: Int, first: Int = 0, change: (Int) -> Unit) {
        val index = value - first
        field(title, values.getOrNull(index) ?: value.toString()) {
            change(first + if (index in 0 until values.lastIndex) index + 1 else 0)
            dirty = true
        }
    }

    private fun skirmishFields(selection: SkirmishSelection) {
        field("AI 数量", selection.options.aiCount.toString()) { selection.nextCount(); dirty = true }
        field("游戏模式", selection.teamLabel) { selection.nextTeam(); dirty = true }
    }

    private fun difficultyField() {
        val room = page == Page.ROOM
        preset("人机难度", listOf("非常简单", "简单", "中等", "困难", "非常困难", "不可能"),
            if (room) roomOptions.aiDifficulty else difficulty, -2) {
            if (room) roomOptions = roomOptions.copy(aiDifficulty = it) else difficulty = it
        }
    }

    private fun prompt(title: String, value: String, changed: (String) -> Unit) {
        val generation = pageGeneration
        host.requestTextInput(title, value) { answer -> host.post(Runnable {
            if (!closed && generation == pageGeneration && answer != null) { changed(answer); dirty = true }
        }) }
    }

    private var commandGeneration = 0L
    private fun submit(command: GameCommand, allowWhilePending: Boolean = false, success: () -> Unit = {}) {
        if (closed || (pending && !allowWhilePending)) return
        val generation = ++commandGeneration
        pending = true
        showStatus("正在处理…")
        client.submit(command) { result -> host.post(Runnable {
            // 取消加入后的旧连接回调和关闭后的回调不能改写当前展示状态。
            if (!closed && generation == commandGeneration) {
                pending = false
                when (result) {
                    CommandResult.Success -> { success(); showStatus("") }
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
                Page.SINGLE -> open(Page.CONTENT)
                Page.HOST, Page.JOIN -> if (!pending) open(connectionReturn)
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
        if (focused < 0) focused = if (direction > 0) -1 else 0
        do { focused = (focused + direction + buttons.size) % buttons.size } while (buttons[focused].isDisabled)
        val button = buttons[focused]
        stage?.keyboardFocus = button
        root.validate()
        if (button.isDescendantOf(body)) {
            val position = button.localToAscendantCoordinates(body, Vector2())
            scroller.scrollTo(position.x, position.y, button.width, button.height)
        }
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
