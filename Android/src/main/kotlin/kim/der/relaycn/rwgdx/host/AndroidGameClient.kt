package kim.der.relaycn.rwgdx.host

import android.app.Activity
import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.gameFramework.j.m as MasterServer
import com.corrodinggames.rts.gameFramework.j.f as ServerEntry
import com.corrodinggames.rts.appFramework.LevelSelectActivity
import com.corrodinggames.rts.appFramework.MultiplayerBattleroomActivity
import com.corrodinggames.rts.appFramework.updateServerPrompt
import com.corrodinggames.rts.game.p as Player
import com.corrodinggames.rts.gameFramework.k
import com.corrodinggames.rts.gameFramework.j.ae
import com.corrodinggames.rts.gameFramework.j.RoomChat
import com.corrodinggames.rts.gameFramework.j.at
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwframework.plugin.GameSettings
import kim.der.relaycn.rwframework.plugin.SettingsTransaction
import kim.der.relaycn.rwframework.plugin.SettingsTransactions
import kim.der.relaycn.rwgdx.plugin.HostResources
import java.util.concurrent.CopyOnWriteArrayList
import java.net.Socket

/** 所有引擎变更由 UiHost 串行调度；宿主每帧调用 refresh 更新原版网络状态。 */
class AndroidGameClient(
    private val engine: k,
    private val activity: Activity,
    private val view: AndroidGameView,
    private val host: UiHost
) : GameClient, GameContent, GameSettings, AutoCloseable {
    private val listeners = CopyOnWriteArrayList<GameListener>()
    private val directory = ServerDirectory()
    @Volatile private var state = GameSnapshot()
    @Volatile private var generation = 0L
    @Volatile private var closed = false
    private val connectionLock = Any()
    private var pendingSocket: Socket? = null
    private var joinCompletion: ((CommandResult) -> Unit)? = null
    private var joinDeadline = 0L
    private var handshakeStarted = false
    private var running = false
    private var paused = false
    private val chat = RoomChat()
    private val reporting = CrashReporting(AndroidPluginStorage(activity))
    private val singlePlayerMaps = buildList {
        fun scan(path: String) {
            activity.assets.list(path).orEmpty().sorted().forEach { name ->
                val entry = "$path/$name"
                if (name.endsWith(".tmx", true)) add(GameMap(entry, LevelSelectActivity.convertLevelFileNameForDisplay(name)))
                else if (!name.contains('.')) scan(entry)
            }
        }
        // APK 的 menu_background 也含有 TMX，只扫描玩家可以启动的目录。
        for (category in listOf("normal", "skirmish", "challenge", "survival")) scan("maps/$category")
    }
    private val roomMaps = singlePlayerMaps.filter { it.id.startsWith(SKIRMISH_PATH) }
    private val gameContent = AndroidGameContent(engine, singlePlayerMaps,
        { scenario, request ->
            startMap(scenario.mapId, request.difficulty, scenario.kind == GameContentSnapshot.ScenarioKind.SANDBOX, request.skirmish)
        },
        { check(!engine.bU.C && joinCompletion == null && !running) { "请先退出当前游戏或房间" } },
        { check(running && !engine.bU.C && !engine.bY.g()) { "只能保存正在进行的单人游戏" } },
        { engine.a(activity, view, false); running = true; paused = false })

    init { refresh() }
    /** 读取最近一次发布的游戏快照，不触发引擎轮询。 */
    override fun snapshot() = state
    /** 返回安卓内容服务缓存的地图、存档等内容快照。 */
    override fun content() = directory.content(gameContent.snapshot)

    private fun refreshServers(completion: (GameContentResult) -> Unit) {
        val net = engine.bU
        fun entries() = net.bk.filterIsInstance<ServerEntry>()
        // 原版在成功回调之后才清除上一批记录，空列表也必须能替换旧结果。
        var previous = -1
        directory.refresh(host, { listeners.forEach { it.onSnapshot(state) } }, completion, { done ->
            synchronized(MasterServer.f) {
                previous = entries().filterNot { it.a }.maxOfOrNull { it.p } ?: -1
                net.bj = null
            }
            MasterServer.a(done)
        }) {
            synchronized(MasterServer.f) {
                net.bj?.let { error(it) }
                entries().filter { it.e == null && (it.a || it.p > previous) }.map { row ->
                    directory.server(row.b, row.n, if (row.a) row.d else row.c, row.g, if (row.a) 0 else row.A,
                        row.q?.let { LevelSelectActivity.convertLevelFileNameForDisplay(it) }, row.v, row.w, row.m, row.k)
                }
            }
        }
    }
    /** 在宿主队列执行内容请求。即使请求被拒绝，也会尝试刷新内容和游戏快照，再回调结果。 */
    override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) {
        host.post(Runnable {
            if (closed) { completion(GameContentResult.Rejected("客户端已关闭")); return@Runnable }
            if (request == GameContentRequest.RefreshServers) {
                if (joinCompletion == null) refreshServers(completion)
                else completion(GameContentResult.Rejected("请先取消正在建立的连接"))
                return@Runnable
            }
            val result = try {
                gameContent.execute(request)
                GameContentResult.Success
            } catch (failure: Exception) {
                Gdx.app.error("AndroidGameContent", "内容操作失败", failure)
                GameContentResult.Rejected(failure.message ?: failure.toString())
            }
            try {
                gameContent.refresh()
                refresh()
                listeners.forEach { it.onSnapshot(state) }
            }
            finally { completion(result) }
        })
    }
    /** 订阅后续快照和事件，取消订阅时移除此监听器。初始状态可通过 [snapshot] 读取。 */
    override fun subscribe(listener: GameListener): Subscription {
        listeners.add(listener)
        return Subscription { listeners.remove(listener) }
    }

    /** 在宿主队列处理命令。入房结果等待握手，房主开局时检测到的载图失败会以拒绝结果返回。 */
    override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
        host.post(Runnable {
            if (closed) { completion(CommandResult.Rejected("客户端已关闭")); return@Runnable }
            val result = try {
                if (command is GameCommand.JoinServer) { join(command, completion); return@Runnable }
                execute(command)
                val loadError = refreshSnapshot()
                if (command == GameCommand.StartGame && loadError != null) {
                    CommandResult.Rejected(loadError)
                } else CommandResult.Success
            } catch (failure: Exception) {
                Gdx.app.error("AndroidGameClient", "命令失败: ${command.javaClass.simpleName}", failure)
                CommandResult.Rejected(failure.message ?: failure.toString())
            }
            completion(result)
        })
    }

    /** 在协议回调内同步退出，防止旧的清理命令跨帧影响新对局。 */
    internal fun leaveProtocolGame() {
        execute(GameCommand.LeaveGame())
        refresh()
    }

    private fun execute(command: GameCommand) {
        val net = engine.bU
        when (command) {
            is GameCommand.HostRoom -> {
                require(command.playerName.isNotBlank()) { "玩家名称不能为空" }
                check(!net.C && joinCompletion == null) { "请先退出当前房间或连接" }
                net.b("starting new")
                net.y = command.playerName.trim(); net.n = command.password?.takeIf { it.isNotEmpty() }
                net.o = command.useMods; net.q = command.publicRoom
                check(net.t()) { "创建房间失败" }
            }
            is GameCommand.JoinServer -> error("连接必须经过异步入口")
            GameCommand.CancelJoin -> cancelJoin("连接已取消")
            is GameCommand.ConfigureRoom -> {
                check(net.C && net.D && !net.aY) { "仅房主可修改尚未开局的房间" }
                val value = command.options
                require(roomMaps.any { it.id == value.mapId }) { "房间只能选择内置遭遇战地图" }
                require(value.startingCredits in 0..8 && value.fog in 0..2 && value.aiDifficulty in -2..3)
                require(value.startingUnits in 1..5 && value.incomeMultiplier.isFinite() && value.incomeMultiplier > 0)
                val previous = net.aA
                val next = previous.b()
                next.a = at.a; next.b = value.mapId.removePrefix(SKIRMISH_PATH)
                next.c = value.startingCredits; next.d = value.fog; next.f = value.aiDifficulty
                next.g = value.startingUnits; next.h = value.incomeMultiplier
                next.i = value.noNukes; next.l = value.sharedControl
                try { net.aA = next; net.b(); net.n(); net.q() }
                catch (failure: Exception) { net.aA = previous; throw failure }
            }
            is GameCommand.SetPlayerTeam -> setPlayerTeam(command)
            is GameCommand.KickPlayer -> {
                check(net.C && net.D && !net.aY) { "仅房主可在房间内移除玩家" }
                val player = requireNotNull(Player.i(command.playerId)) { "玩家不存在" }
                require(player !== net.A) { "不能移除自己" }; net.d(player)
            }
            GameCommand.StartGame -> startRoom()
            is GameCommand.StartSinglePlayer -> startMap(command.mapId, command.difficulty, false, command.skirmish)
            GameCommand.PauseGame -> { check(running) { "没有游戏可暂停" }; view.onParentPause(); paused = true }
            GameCommand.ResumeGame -> {
                check(running) { "没有游戏可恢复" }
                engine.a(activity, view, false)
                view.onParentResume()
                paused = false
            }
            is GameCommand.LeaveGame -> {
                cancelJoin(command.reason); net.b(command.reason); engine.C()
                engine.bs = false
                running = false
                paused = false
                view.clearTouches()
                // 卸图后仍按对局模式绘制会触发原版 finish。销毁时菜单已解绑，不能再次加载背景。
                if (view.getInGameActivity() != null) {
                    engine.a(activity, view, true)
                }
            }
            GameCommand.ReturnToRoom -> { check(net.C && net.D && net.aY) { "仅房主可结束联网对局" }; net.x() }
            is GameCommand.SendChat -> {
                require(command.text.isNotBlank()) { "消息不能为空" }; check(net.C) { "尚未进入房间" }
                if (command.teamOnly) net.j(command.text) else net.k(command.text)
            }
            is GameCommand.ApplySettings -> applySettings(command.values)
        }
    }

    private fun startMap(mapId: String, difficulty: Int, sandbox: Boolean, skirmish: SkirmishOptions?) {
        val net = engine.bU
        check(!net.C && joinCompletion == null && !running) { "请先退出当前游戏或房间" }
        require(singlePlayerMaps.any { it.id == mapId }) { "地图不存在" }
        require(difficulty in -2..3) { "无效难度" }
        val skirmishMap = mapId.startsWith(SKIRMISH_PATH)
        skirmish?.validateFor(skirmishMap, sandbox)
        val options = skirmish ?: if (sandbox) gameContent.snapshot.sandboxDefaults else SkirmishOptions()
        val previous = engine.bN.aiDifficulty
        engine.bN.aiDifficulty = difficulty
        try {
            LevelSelectActivity.loadSinglePlayerMapRaw(mapId, skirmishMap, options.aiCount, options.alliedAiCount,
                options.teamedUp, sandbox)
            if (sandbox) {
                // 与 APK startSandbox 一致，先建本地配置房间，载图时引擎从 net.p 启用编辑器。
                net.b("starting singleplayer (sandbox)")
                net.y = "You"
                net.o = true
                check(net.r()) { "沙盒初始化失败" }
                net.aA.f = difficulty
            } else {
                check(engine.bI?.X == true) { "地图未加载" }
                engine.a(activity, view, false)
                running = true
                paused = false
            }
        } catch (failure: Exception) {
            engine.bN.aiDifficulty = previous
            if (sandbox && net.C) net.b("Sandbox setup failed")
            throw failure
        }
    }

    private fun canStartRoom(net: ae): Boolean {
        if (!net.C || net.aY) return false
        val map = net.aA.b
        return if (net.D) !map.isNullOrBlank() && map != "<没有地图>" else net.I
    }

    private fun startRoom() {
        val net = engine.bU
        check(canStartRoom(net)) { "当前房间无法开始游戏" }
        if (!net.D) {
            // 代理房主只向服务器申请开局，收到原版开局包后才载图。
            net.i("-start")
            return
        }
        // G() 按原版配置解析内置图和自定义图，存档由 startGameCommon 单独读取。
        net.aB = if (net.aA.a == at.c) null else checkNotNull(ae.G()) { "不支持的地图来源" }
        net.q(); net.n()
        check(net.a(null, false)) { "原版引擎拒绝开局" }
    }

    private fun setPlayerTeam(command: GameCommand.SetPlayerTeam) = synchronized(engine.bU) {
        val net = engine.bU
        check(net.C && !net.aY) { "只能在房间内修改队伍" }
        require(command.playerId in 0 until Player.f) { "无效的玩家槽位" }
        val player = requireNotNull(Player.i(command.playerId)) { "玩家不存在" }
        val controller = net.H()
        if (!controller) {
            check(player === net.A) { "无权修改此玩家" }
            check(!net.aA.m) { "房间已锁定队伍" }
        }

        val wasSpectator = player.a()
        val fixedTeams = !controller && net.aA.n
        // 旧菜单从观战返回时会传入当前队伍 -3，按实际战斗槽位分配默认队伍。
        val returnToDefaultTeam = wasSpectator && command.team == SPECTATOR
        require(command.spectator || returnToDefaultTeam || command.team in 0 until Player.c) { "无效队伍" }
        check(command.spectator || wasSpectator || !fixedTeams) { "服务器已固定槽位对应的队伍" }
        val slot = when {
            command.spectator -> {
                if (wasSpectator) return@synchronized
                check(net.aA.o) { "服务器已禁止观战" }
                check(Player.z() >= 0) { "没有空余观战位" }
                SPECTATOR
            }
            wasSpectator && player.l >= Player.c -> {
                val free = Player.y()
                check(free >= 0) { "没有空余战斗位" }
                free
            }
            else -> player.l
        }
        val team = when {
            command.spectator -> SPECTATOR
            returnToDefaultTeam || fixedTeams -> slot % 2
            else -> command.team
        }
        if (net.D) {
            if (slot != player.l) net.a(player, slot)
            if (command.spectator) check(player.a()) { "没有空余观战位" }
            else player.s = team
            net.o(); net.q()
        } else if (slot != player.l || (wasSpectator && fixedTeams)) {
            // 原版 fb 的移动命令把槽位加一（观战为 -2），自动分队传 -1。
            val move = if (net.I) "-move ${player.l + 1}" else "-self_move"
            val moveTeam = if (command.spectator || team == 0 || fixedTeams) -1 else team
            net.i("$move ${slot + 1} $moveTeam")
            if (!command.spectator && team == 0 && slot % 2 != 0 && !fixedTeams) {
                if (net.I) net.i("-team ${slot + 1} 1") else net.i("-self_team 1")
            }
        } else {
            net.b(player, team)
        }
    }

    private fun applySettings(values: Map<String, String>) {
        SettingsTransactions.commit(listOf(prepareSettings(values)))?.let {
            Gdx.app.error("GameClient", "设置已保存，资源清理失败", it)
        }
    }

    /** 校验设置并保存旧值，返回可提交和回滚的事务，准备阶段不写入设置。 */
    override fun prepareSettings(values: Map<String, String>) = reporting.prepare(values, ::prepareEngineSettings)

    private fun prepareEngineSettings(values: Map<String, String>): SettingsTransaction {
        EngineSettings.validate(EngineSettings.common, values)
        val old = values.keys.associateWith { engine.bN.getValueDynamic(it) }
        fun write(settings: Map<String, String?>) {
            settings.forEach { (key, value) -> check(engine.bN.setValueDynamic(key, value)) { "设置失败: $key" } }
            check(engine.bN.save()) { "保存设置失败" }
        }
        return object : SettingsTransaction {
            override fun commit() = write(values)
            override fun rollback() = write(old)
        }
    }

    private fun join(command: GameCommand.JoinServer, completion: (CommandResult) -> Unit) {
        val net = engine.bU
        check(!net.C && joinCompletion == null) { "已有连接或房间" }
        require(command.address.isNotBlank() && command.playerName.isNotBlank()) { "服务器地址和玩家名称不能为空" }
        val address = command.address.trim()
        val lookup = directory.lookup(address)
        net.b("starting new"); net.y = command.playerName.trim(); net.n = command.password
        val token = synchronized(connectionLock) { ++generation }
        joinCompletion = completion; handshakeStarted = false
        joinDeadline = System.nanoTime() + JOIN_TIMEOUT_NANOS
        val deadline = joinDeadline
        Thread({
            try {
                val endpoint = lookup?.resolve(deadline) { complete ->
                    MasterServer.a(object : com.corrodinggames.rts.gameFramework.j.x() {
                        override fun a(address: String) = complete(Result.success(address))
                        override fun a(reason: String?, type: Int, failure: Exception?) {
                            complete(Result.failure(IllegalStateException(reason ?: "查询房间地址失败", failure)))
                        }
                    }, lookup.id, lookup.queryId, command.password)
                } ?: address
                if (synchronized(connectionLock) { closed || token != generation }) return@Thread
                val socket = ae.b(endpoint, false)
                val accepted = synchronized(connectionLock) {
                    if (closed || token != generation) false
                    else { pendingSocket = socket; true }
                }
                if (!accepted) { socket.close(); return@Thread }
                try {
                    host.post(Runnable {
                        // 取消方可在 GL 队列停止后回收尚未交给引擎的连接。
                        val current = synchronized(connectionLock) {
                            if (pendingSocket !== socket || closed || token != generation) false
                            else { pendingSocket = null; true }
                        }
                        if (!current) return@Runnable
                        try { check(net.a(socket)) { "服务器拒绝连接" }; handshakeStarted = true }
                        catch (failure: Exception) {
                            HostResources.close(
                                { socket.close() },
                                { net.b("Join failed") },
                                { finishJoin(CommandResult.Rejected(failure.message ?: failure.toString())) }
                            )
                        }
                    })
                } catch (failure: Exception) {
                    synchronized(connectionLock) { if (pendingSocket === socket) pendingSocket = null }
                    socket.close()
                    throw failure
                }
            } catch (failure: Exception) {
                host.post(Runnable {
                    if (!closed && token == generation) finishJoin(CommandResult.Rejected(failure.message ?: failure.toString()))
                })
            }
        }, "rw-android-connect").apply { isDaemon = true; start() }
        refresh()
    }

    private fun finishJoin(result: CommandResult) {
        val callback = joinCompletion
        joinCompletion = null; handshakeStarted = false
        callback?.invoke(result)
    }

    private fun cancelJoin(reason: String) {
        val abandoned = synchronized(connectionLock) {
            ++generation
            pendingSocket.also { pendingSocket = null }
        }
        val callback = joinCompletion
        joinCompletion = null
        handshakeStarted = false
        // 先失效旧会话，再逐项清理；网络或回调失败不能遗留另一个资源。
        HostResources.close(
            { abandoned?.close() },
            { if (callback != null) engine.bU.b(reason) },
            { callback?.invoke(CommandResult.Rejected(reason)) }
        )
    }

    private fun loadRoomMap(net: ae): String? {
        val loaded = try {
            MultiplayerBattleroomActivity.startGameCommon()
            engine.bI?.X == true
        } catch (failure: RuntimeException) {
            Gdx.app.error("AndroidGameClient", MAP_LOAD_ERROR, failure)
            false
        }
        if (!loaded) {
            // 原版 V() 在每次开局时清除 be/bf，房主可留在本房间重选并重试。
            net.be = true
            if (net.D) {
                net.aY = false
                net.h("Map load failed.")
            } else {
                net.b("Map load failed")
            }
            return MAP_LOAD_ERROR
        }
        net.bf = true
        engine.a(activity, view, false)
        running = true
        paused = false
        return null
    }

    /** 检查入房握手、超时和开局载图，发布快照变化、聊天增量及载图错误。 */
    fun refresh() { refreshSnapshot() }

    private fun refreshSnapshot(): String? {
        directory.poll(System.nanoTime())
        val net = engine.bU
        // 远端断开只从 aO 移除连接。候场时要释放房间，开局后保留原版的断线画面。
        val disconnected = net.C && !net.D && net.aO.isEmpty()
        val lobbyDisconnected = disconnected && joinCompletion == null && !net.aY && !running
        if (joinCompletion != null) {
            when {
                handshakeStarted && (!net.C || disconnected) -> cancelJoin(DISCONNECTED)
                net.C && net.A != null -> finishJoin(CommandResult.Success)
                System.nanoTime() >= joinDeadline -> cancelJoin("等待入房握手超时")
            }
        } else if (lobbyDisconnected) {
            net.b(DISCONNECTED)
        }
        val loadError = if (!closed && net.C && net.aY && !running && !net.be) loadRoomMap(net) else null
        if (running && net.C && !net.aY) { running = false; paused = false }
        val phase = when {
            closed -> GamePhase.CLOSED
            joinCompletion != null -> GamePhase.CONNECTING
            running -> if (paused) GamePhase.PAUSED else GamePhase.PLAYING
            net.C -> GamePhase.ROOM
            else -> GamePhase.MENU
        }
        val room = if (net.C) net.aA.let { config ->
            val map = config.b.orEmpty()
            val mapId = if (config.a == at.a && map.isNotBlank()) SKIRMISH_PATH + map else map
            val players = (0 until Player.f).mapNotNull { slot ->
                Player.i(slot)?.let { PlayerSnapshot(it.l, it.w ?: "Player", it.s, it === net.A, it.a()) }
            }
            RoomSnapshot(net.D, RoomOptions(mapId, config.c, config.h, config.d, config.g, config.f, config.i, config.l),
                players, canStartRoom(net))
        } else null
        val settings = EngineSettings.common.map { id -> EngineSettings.setting(id, engine.bN.getValueDynamic(id)) }
        val maps = if (room == null) singlePlayerMaps else roomMaps
        val next = GameSnapshot(phase, net.y ?: "Player", room, maps, settings + reporting.setting, running)
        if (next != state) {
            val previous = state
            state = next
            if ((previous.phase == GamePhase.CONNECTING || previous.room != null) &&
                phase != GamePhase.CONNECTING && room == null) {
                val token = generation
                activity.runOnUiThread { if (token == generation) activity.updateServerPrompt(dismiss = true) }
            }
            listeners.forEach { it.onSnapshot(next) }
        }
        if (room != null && phase != GamePhase.CONNECTING) {
            chat.poll(net.aE) { event -> listeners.forEach { it.onEvent(event) } }
        }
        // 先发布断线后的菜单/房间快照，再交付错误，避免阶段切换清掉提示。
        val error = if (lobbyDisconnected) DISCONNECTED else loadError
        if (error != null) listeners.forEach { it.onEvent(GameEvent.Error(error)) }
        return loadError
    }

    /** 仅首次关闭时取消入房并断开网络，刷新关闭状态后移除监听器。 */
    override fun close() {
        if (closed) return
        closed = true
        HostResources.close(
            { directory.close() },
            { cancelJoin("客户端关闭") },
            { engine.bU.b("Application closed") },
            { running = false; paused = false; refresh() },
            { listeners.clear() }
        )
    }

    private companion object {
        const val JOIN_TIMEOUT_NANOS = 30_000_000_000L
        const val SKIRMISH_PATH = "maps/skirmish/"
        const val SPECTATOR = -3
        const val DISCONNECTED = "服务器断开连接"
        const val MAP_LOAD_ERROR = "联网地图加载失败"
    }
}
