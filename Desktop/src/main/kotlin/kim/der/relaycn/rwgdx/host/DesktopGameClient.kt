package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.gameFramework.j.n as MasterServer
import com.corrodinggames.rts.gameFramework.j.g as ServerEntry
import com.corrodinggames.rts.gameFramework.l
import com.corrodinggames.rts.gameFramework.j.ac
import com.corrodinggames.rts.gameFramework.j.ad
import com.corrodinggames.rts.gameFramework.j.ae
import com.corrodinggames.rts.gameFramework.j.ah
import com.corrodinggames.rts.gameFramework.j.ai
import com.corrodinggames.rts.gameFramework.j.c
import com.corrodinggames.rts.game.n as Player
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwframework.plugin.GameSettings
import kim.der.relaycn.rwframework.plugin.SettingsTransaction
import kim.der.relaycn.rwframework.plugin.SettingsTransactions
import kim.der.relaycn.rwgdx.plugin.HostResources
import java.io.File
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

private const val SKIRMISH_MAP_ROOT = "maps/skirmish/"
private const val SPECTATOR = -3
private const val AUTO_TEAM = -1
private val noMapNames = setOf("<No Map>", "<NULL>", "<CHAT ONLY>")

/** 将桌面引擎的网络回调转交宿主队列，向界面提供游戏快照、事件和命令入口。 */
class DesktopGameClient(private val engine: l, private val view: DesktopGameView, private val host: UiHost) : GameClient, GameSettings, GameContent, AutoCloseable {
    private val listeners = CopyOnWriteArrayList<GameListener>()
    private val directory = ServerDirectory()
    @Volatile private var state = GameSnapshot()
    private val connectionLock = Any()
    private var pendingSocket: Socket? = null
    private var activeSocket: Socket? = null
    private var joinCompletion: ((CommandResult) -> Unit)? = null
    private var joinDeadline = 0L
    private var joinGeneration = 0L
    private var paused = false
    @Volatile private var closed = false
    private val gameContent by lazy { DesktopGameContent(engine) }
    /** 读取桌面内容服务缓存的地图、存档等内容快照。 */
    override fun content() = directory.content(gameContent.snapshot)

    private fun refreshServers(completion: (GameContentResult) -> Unit) {
        val net = engine.bX
        fun entries() = net.bi.filterIsInstance<ServerEntry>()
        // 原版在成功回调之后才清除上一批记录，空列表也必须能替换旧结果。
        var previous = -1
        directory.refresh(host, { listeners.forEach { it.onSnapshot(state) } }, completion, { done ->
            synchronized(MasterServer.f) {
                previous = entries().filterNot { it.a }.maxOfOrNull { it.p } ?: -1
                net.bh = null
            }
            MasterServer.a(done)
        }) {
            synchronized(MasterServer.f) {
                net.bh?.let { error(it) }
                entries().filter { it.e == null && (it.a || it.p > previous) }.map { row ->
                    directory.server(row.b, row.n, if (row.a) row.d else row.c, row.g, if (row.a) 0 else row.A,
                        row.q?.let { com.corrodinggames.rts.appFramework.i.e(it) }, row.v, row.w, row.m, row.k)
                }
            }
        }
    }
    /** 在宿主队列处理内容请求，入房期间拒绝执行。场景、存档或回放启动后恢复游戏视图。 */
    override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) {
        host.post(Runnable {
            if (closed) { completion(GameContentResult.Rejected("客户端已关闭")); return@Runnable }
            if (request == GameContentRequest.RefreshServers) {
                if (joinCompletion == null) refreshServers(completion)
                else completion(GameContentResult.Rejected("请先取消正在建立的连接"))
                return@Runnable
            }
            val result = try {
                check(joinCompletion == null) { "请先取消正在建立的连接" }
                gameContent.execute(request)
                if (request is GameContentRequest.StartScenario || request is GameContentRequest.LoadSave || request is GameContentRequest.PlayReplay) {
                    paused = false; engine.bH = false; engine.aq = false; engine.a(null, view, false)
                }
                refresh()
                listeners.forEach { it.onSnapshot(state) }
                GameContentResult.Success
            } catch (failure: Exception) {
                Gdx.app.error("GameContent", "内容操作失败", failure)
                GameContentResult.Rejected(failure.message ?: failure.toString())
            }
            completion(result)
        })
    }
    private val reporting = CrashReporting(kim.der.relaycn.rwgdx.plugin.GdxPluginStorage())
    private val settingsIds = EngineSettings.common + "renderVsync"
    private val maps = File("assets/$SKIRMISH_MAP_ROOT").let { root ->
        if (root.isDirectory) root.walkTopDown().filter { it.isFile && it.extension == "tmx" }
            .map { GameMap(SKIRMISH_MAP_ROOT + it.relativeTo(root).invariantSeparatorsPath, com.corrodinggames.rts.appFramework.i.e(it.name)) }.toList()
        else emptyList()
    }
    init {
        engine.bX.d = object : ac() {
            override fun b() = dispatch {
                com.corrodinggames.rts.appFramework.n.r()
                if (engine.bL == null || !engine.bL.W) {
                    engine.bX.af(); emit(GameEvent.Error("地图加载失败"))
                } else {
                    engine.bX.bd = true; engine.bH = false; engine.aq = false
                    engine.a(null, view, false); paused = false; refresh()
                }
            }
            override fun c() = dispatch { refresh() }
            override fun a(player: Player) = dispatch { refresh() }
            // 只展示原版已入聊天队列的消息，避免把房主收包和玩家注册回调再显示一次。
            override fun a(id: Int, name: String?, text: String, connection: c?) =
                dispatch { emit(GameEvent.Chat(id, name ?: "系统", text)) }
            // 原版传来的是玩家名。密码握手超时等未注册连接没有玩家对象。
            override fun b(connection: c?, playerName: String?) {
                val socket = connection?.d ?: return
                val generation = synchronized(connectionLock) {
                    // 旧连接可能在新入房开始后才通知断线，不能只捕获当前代次。
                    if (activeSocket !== socket) return
                    joinGeneration
                }
                dispatchConnection(socket, generation) {
                    val message = "服务器断开连接"
                    // 原版只移除连接。候场断线和主动离房共用网络清理与菜单背景恢复，已开局则保留战场。
                    val net = engine.bX
                    if (net.B && !net.aW && !hasGame()) execute(GameCommand.LeaveGame(message))
                    else finishJoin(CommandResult.Rejected(message))
                    refresh()
                    emit(GameEvent.Error(message))
                }
            }
            override fun a(prompt: ae) {
                val (socket, generation) = synchronized(connectionLock) {
                    (activeSocket ?: return) to joinGeneration
                }
                dispatchConnection(socket, generation) {
                    val title = if (prompt.d) prompt.b ?: "服务器提问" else PasswordInput.SERVER
                    host.requestTextInput(title, "") { answer ->
                        // 原版回复直接操作全局网络对象，显示和回复都必须仍属于发起会话。
                        dispatchConnection(socket, generation) {
                            if (answer == null) prompt.a() else prompt.a(answer)
                        }
                    }
                }
            }
            override fun d() = dispatch { refresh() }
        }
        gameContent.refresh()
        refresh()
    }
    private fun dispatch(action: () -> Unit) = host.post(Runnable { if (!closed) action() })
    private fun dispatchConnection(socket: Socket, generation: Long, action: () -> Unit) = dispatch {
        synchronized(connectionLock) {
            if (!closed && activeSocket === socket && joinGeneration == generation) action()
        }
    }
    /** 读取最近一次发布的游戏快照，不触发引擎轮询。 */
    override fun snapshot() = state
    /** 订阅后续快照和事件，取消订阅时移除此监听器。初始状态可通过 [snapshot] 读取。 */
    override fun subscribe(listener: GameListener): Subscription {
        listeners.add(listener)
        return Subscription { listeners.remove(listener) }
    }
    /** 在调用线程依次通知已订阅的监听器，跨线程调用方应先投递到宿主队列。 */
    fun emit(event: GameEvent) { listeners.forEach { it.onEvent(event) } }
    /** 将命令交给宿主队列，入房命令在握手成功、失败、取消或超时后交付结果。 */
    override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
        host.post(Runnable {
            if (closed) { completion(CommandResult.Rejected("客户端已关闭")); return@Runnable }
            val result = try {
                if (command is GameCommand.JoinServer) { join(command, completion); return@Runnable }
                execute(command); refresh(); CommandResult.Success
            } catch (failure: Exception) {
                Gdx.app.error("GameClient", "命令执行失败: ${command.javaClass.simpleName}", failure)
                CommandResult.Rejected(failure.message ?: failure.toString())
            }
            completion(result)
        })
    }

    /** 协议结束和载图失败时同步回到菜单，避免排队的清理误关重连后的对局。 */
    internal fun leaveProtocolGame() {
        execute(GameCommand.LeaveGame())
        refresh()
    }

    private fun execute(command: GameCommand) {
        val net = engine.bX
        when (command) {
            is GameCommand.HostRoom -> {
                check(!net.B && joinCompletion == null) { "请先退出当前房间或连接" }
                require(command.playerName.isNotBlank()) { "玩家名称不能为空" }
                net.b("starting new"); net.y = command.playerName.trim()
                net.n = command.password?.takeIf { it.isNotEmpty() }; net.o = command.useMods; net.q = command.publicRoom
                check(net.b(false)) { "创建房间失败" }
            }
            is GameCommand.JoinServer -> error("连接命令必须使用异步入口")
            // 握手可能先于排队的取消命令完成，已入房时只能由 LeaveGame 断开。
            GameCommand.CancelJoin -> if (joinCompletion != null) cancelJoin("连接已取消")
            is GameCommand.ConfigureRoom -> {
                check(isLobbyOpen(net)) { "当前房间不可修改配置" }
                check(net.aw()) { "无权修改房间配置" }
                val options = command.options
                require(options.incomeMultiplier.isFinite() && options.incomeMultiplier > 0)
                val config = checkNotNull(net.e()) { "房间配置不可用" }
                applyRoomMap(net, config, options.mapId)
                config.c = options.startingCredits
                config.d = options.fog; config.g = options.startingUnits; config.f = options.aiDifficulty
                config.h = options.incomeMultiplier; config.i = options.noNukes; config.l = options.sharedControl
                net.a(config)
            }
            is GameCommand.SetPlayerTeam -> setPlayerTeam(net, command)
            is GameCommand.KickPlayer -> {
                check(net.C) { "仅房主可以移除玩家" }
                val player = requireNotNull(Player.k(command.playerId)) { "玩家不存在" }
                require(player !== net.z) { "不能移除自己" }; net.e(player)
            }
            GameCommand.StartGame -> {
                check(canStartRoom(net)) { "当前无法开局" }
                if (net.C) startRoom() else net.k("-start")
            }
            is GameCommand.StartSinglePlayer -> {
                check(!net.B && joinCompletion == null) { "请先退出当前房间或连接" }
                require(maps.any { it.id == command.mapId } || gameContent.snapshot.scenarios.any { it.mapId == command.mapId }) {
                    "地图不存在"
                }
                require(command.difficulty in -2..3) { "无效难度" }
                val skirmish = command.mapId.startsWith(SKIRMISH_MAP_ROOT)
                command.skirmish?.validateFor(skirmish, sandbox = false)
                val options = command.skirmish ?: SkirmishOptions()
                engine.bv = false; engine.bQ.aiDifficulty = command.difficulty
                check(engine.bQ.save()) { "保存难度设置失败" }
                com.corrodinggames.rts.appFramework.i.a(command.mapId, skirmish, options.aiCount, options.alliedAiCount,
                    options.teamedUp, true)
                net.b("starting singleplayer"); net.y = "You"; net.o = true
                check(net.S()) { "创建单机房间失败" }
                val config = checkNotNull(net.e()); config.f = command.difficulty; net.a(config)
                startRoom()
            }
            GameCommand.PauseGame -> { check(hasGame()) { "没有可暂停的游戏" }; paused = true; engine.aq = true }
            GameCommand.ResumeGame -> { check(hasGame()) { "没有可恢复的游戏" }; paused = false; engine.aq = false; engine.a(null, view, false) }
            is GameCommand.LeaveGame -> {
                cancelJoin(command.reason)
                engine.bv = false; engine.bG = false; engine.aq = false; paused = false; engine.a(null, view, true)
            }
            GameCommand.ReturnToRoom -> { check(net.C) { "仅房主可以返回房间" }; net.ag(); paused = false }
            is GameCommand.SendChat -> { require(command.text.isNotBlank()); check(net.B) { "尚未进入房间" }; if (command.teamOnly) net.l(command.text) else net.m(command.text) }
            is GameCommand.ApplySettings -> {
                SettingsTransactions.commit(listOf(prepareSettings(command.values)))?.let {
                    Gdx.app.error("GameClient", "设置已保存，资源清理失败", it)
                }
            }
        }
    }

    /** 校验设置并保存旧值，提交和回滚都会同步引擎配置与窗口垂直同步选项。 */
    override fun prepareSettings(values: Map<String, String>) = reporting.prepare(values, ::prepareEngineSettings)

    private fun prepareEngineSettings(values: Map<String, String>): SettingsTransaction {
        EngineSettings.validate(settingsIds, values)
        val previous = values.keys.associateWith { engine.bQ.getValueDynamic(it) }
        fun write(settings: Map<String, String?>) {
            settings.forEach { (key, value) -> check(engine.bQ.setValueDynamic(key, value)) { "设置失败: $key" } }
            check(engine.bQ.save()) { "保存设置失败" }
            Gdx.graphics.setVSync(engine.bQ.renderVsync)
            engine.X(); com.corrodinggames.rts.gameFramework.h.a.e()
        }
        return object : SettingsTransaction {
            override fun commit() = write(values)
            override fun rollback() = write(previous)
        }
    }

    private fun isLobbyOpen(net: ad) =
        net.B && joinCompletion == null && !net.aW && !net.o() && !hasGame()

    private fun canStartRoom(net: ad) = isLobbyOpen(net) && net.aw()

    private fun isSelectedMap(map: String) = map.isNotBlank() && map !in noMapNames

    private fun skirmishMapName(mapId: String) = mapId.replace('\\', '/').removePrefix(SKIRMISH_MAP_ROOT)

    private fun skirmishMapId(map: String) = SKIRMISH_MAP_ROOT + skirmishMapName(map)

    private fun roomMapId(config: ah): String {
        val map = config.b.orEmpty()
        return if (config.a == ai.a && isSelectedMap(map)) skirmishMapId(map) else map
    }

    private fun applyRoomMap(net: ad, config: ah, mapId: String) {
        // 仅在换图时更新引擎选项，保留现有自定义地图或存档的来源。
        if (mapId == roomMapId(config)) return
        val path = mapId.replace('\\', '/')
        val name = skirmishMapName(path)
        require(isSelectedMap(name) && name.split('/').none { it.isEmpty() || it == "." || it == ".." || ':' in it }) {
            "无效地图路径"
        }
        if (net.C && path.startsWith(SKIRMISH_MAP_ROOT)) config.a = ai.a
        config.b = name
    }

    private fun setPlayerTeam(net: ad, command: GameCommand.SetPlayerTeam) {
        // 服务器在同一网络对象上处理入房和换位请求，选槽与修改必须连续执行。
        synchronized(net) {
            check(isLobbyOpen(net)) { "当前房间不可调整队伍" }
            require(command.playerId in 0 until Player.f) { "玩家不存在" }
            val player = requireNotNull(Player.k(command.playerId)) { "玩家不存在" }
            val canControl = net.aw()
            check(canControl || player === net.z) { "无权修改该玩家" }
            check(canControl || !net.ay.m) { "房间已锁定队伍" }

            val wasSpectating = player.b()
            if (command.spectator && wasSpectating) return
            val team = if (command.spectator || wasSpectating && command.team == SPECTATOR) AUTO_TEAM else command.team
            require(team == AUTO_TEAM || team in 0 until Player.c) { "队伍编号无效" }
            val slot = when {
                command.spectator -> {
                    check(net.ay.o) { "房间未开放观战" }
                    check(Player.H() >= 0) { "没有空闲观战槽位" }
                    SPECTATOR
                }
                wasSpectating && player.k !in 0 until Player.c ->
                    Player.G().also { check(it >= 0) { "没有空闲参战槽位" } }
                else -> player.k
            }

            if (net.C) {
                if (slot != player.k) net.a(player, slot)
                if (command.spectator) {
                    check(player.b()) { "没有空闲观战槽位" }
                } else {
                    player.r = if (team == AUTO_TEAM) player.k % 2 else team
                }
                net.f()
                net.M()
                net.P()
            } else if (command.spectator || wasSpectating) {
                // self_move 直接写入正队号，0 队只能先移动再用 self_team 设置。
                val wireTeam = if (team <= 0 || !canControl && net.ay.n) AUTO_TEAM else team
                net.a(player, slot, wireTeam)
                if (!command.spectator && team == 0 && slot % 2 != 0 && !(!canControl && net.ay.n)) {
                    if (net.H) net.k("-team ${slot + 1} 1") else net.k("-self_team 1")
                }
            } else {
                check(canControl || !net.ay.n) { "房间要求自动分队" }
                net.b(player, team)
            }
        }
    }

    private fun startRoom() {
        val net = engine.bX
        val map = net.ay.b.orEmpty()
        check(isSelectedMap(map)) { "请先选择地图" }
        // 原版房间页在发送开局包前填入完整路径；协议与地图加载共用这个值。
        net.az = when (net.ay.a) {
            ai.a -> skirmishMapId(map)
            ai.b -> "/SD/rusted_warfare_maps/$map"
            ai.c -> null
            else -> error("不支持的地图来源")
        }
        check(net.ae()) { "开局失败" }
    }
    private fun join(command: GameCommand.JoinServer, completion: (CommandResult) -> Unit) {
        check(joinCompletion == null && !engine.bX.B) { "已有连接或房间" }
        require(command.address.isNotBlank() && command.playerName.isNotBlank())
        val address = command.address.trim()
        val lookup = directory.lookup(address)
        val net = engine.bX
        net.b("starting new"); net.y = command.playerName.trim(); net.n = command.password
        joinCompletion = completion; joinDeadline = System.nanoTime() + 30_000_000_000L
        val generation = synchronized(connectionLock) { activeSocket = null; ++joinGeneration }
        val deadline = joinDeadline
        Thread({
            try {
                val endpoint = lookup?.resolve(deadline) { complete ->
                    MasterServer.a(object : com.corrodinggames.rts.gameFramework.j.w() {
                        override fun a(address: String) = complete(Result.success(address))
                        override fun a(reason: String?, type: com.corrodinggames.rts.gameFramework.j.x?, failure: Exception?) {
                            complete(Result.failure(IllegalStateException(reason ?: "查询房间地址失败", failure)))
                        }
                    }, lookup.id, lookup.queryId, command.password)
                } ?: address
                if (synchronized(connectionLock) { closed || generation != joinGeneration }) return@Thread
                val socket = ad.b(endpoint, false)
                val accepted = synchronized(connectionLock) {
                    if (closed || generation != joinGeneration) false
                    else { pendingSocket = socket; true }
                }
                if (!accepted) { socket.close(); return@Thread }
                try {
                    host.post(Runnable {
                        // 交接和取消共用锁；GL 队列停止时，取消方仍能直接回收 socket。
                        synchronized(connectionLock) {
                            if (closed || generation != joinGeneration || pendingSocket !== socket) return@Runnable
                            pendingSocket = null
                            activeSocket = socket
                            try { check(net.a(socket)) { "服务器拒绝连接" } }
                            catch (failure: Exception) {
                                HostResources.close(
                                    { socket.close() },
                                    { net.b("Join failed") },
                                    { finishJoin(CommandResult.Rejected(failure.message ?: failure.toString())) }
                                )
                            }
                        }
                        refresh()
                    })
                } catch (failure: Exception) {
                    synchronized(connectionLock) { if (pendingSocket === socket) pendingSocket = null }
                    try { socket.close() } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
                    throw failure
                }
            } catch (failure: Exception) {
                dispatch {
                    if (synchronized(connectionLock) { generation == joinGeneration }) {
                        finishJoin(CommandResult.Rejected(failure.message ?: failure.toString()))
                        refresh()
                    }
                }
            }
        }, "rw-desktop-connect").apply { isDaemon = true; start() }
        refresh()
    }
    private fun finishJoin(result: CommandResult) {
        val abandoned = synchronized(connectionLock) {
            ++joinGeneration
            if (result != CommandResult.Success) activeSocket = null
            pendingSocket.also { pendingSocket = null }
        }
        val callback = joinCompletion
        joinCompletion = null
        HostResources.close({ abandoned?.close() }, { callback?.invoke(result) })
    }
    private fun cancelJoin(reason: String) {
        synchronized(connectionLock) {
            // 先断开旧会话，再交付回调，避免回调重入发起的新连接被旧取消操作断开。
            HostResources.close(
                { engine.bX.b(reason) },
                { finishJoin(CommandResult.Rejected(reason)) }
            )
        }
    }
    // 原版加载菜单背景同样会设置 bG，bH 标记其不属于玩家对局。
    private fun hasGame() = engine.bG && !engine.bH
    /** 检查入房超时，收到本地玩家分配后才确认入房。仅在快照变化时通知监听器。 */
    fun refresh() {
        directory.poll(System.nanoTime())
        val net = engine.bX
        // TCP 建连不代表握手完成；服务器分配本地玩家后才报告成功。
        if (joinCompletion != null && net.B && net.z != null && net.aM.isNotEmpty()) finishJoin(CommandResult.Success)
        if (joinCompletion != null && System.nanoTime() >= joinDeadline) {
            cancelJoin("等待入房握手超时")
        }
        val phase = when { closed -> GamePhase.CLOSED; joinCompletion != null -> GamePhase.CONNECTING
            hasGame() -> if (paused) GamePhase.PAUSED else GamePhase.PLAYING
            net.B -> GamePhase.ROOM; else -> GamePhase.MENU }
        val room = if (net.B) net.ay.let { config ->
            RoomSnapshot(
                localIsHost = net.C,
                options = RoomOptions(roomMapId(config), config.c, config.h, config.d, config.g, config.f, config.i, config.l),
                players = (0 until Player.f).mapNotNull { Player.k(it) }.map {
                    PlayerSnapshot(it.k, it.v ?: "Player", it.r, it === net.z, it.b())
                },
                canStart = canStartRoom(net)
            )
        } else null
        val settings = settingsIds.map { key -> EngineSettings.setting(key, engine.bQ.getValueDynamic(key)) }
        val next = GameSnapshot(phase, net.y ?: "Player", room, maps, settings + reporting.setting, hasGame())
        if (state != next) { state = next; listeners.forEach { it.onSnapshot(next) } }
    }
    /** 标记客户端已关闭，取消入房、断开连接并刷新状态，最后清空监听器。 */
    override fun close() {
        synchronized(connectionLock) {
            if (closed) return
            closed = true
        }
        HostResources.close(
            { directory.close() },
            { cancelJoin("客户端关闭") },
            { refresh() },
            { listeners.clear() }
        )
    }
}
