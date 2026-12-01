package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.gameFramework.l
import com.corrodinggames.rts.gameFramework.j.ac
import com.corrodinggames.rts.gameFramework.j.ae
import com.corrodinggames.rts.gameFramework.j.an
import com.corrodinggames.rts.gameFramework.j.ai
import com.corrodinggames.rts.gameFramework.j.c
import com.corrodinggames.rts.game.n as Player
import kim.der.relaycn.rwframework.ui.*
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class DesktopGameClient(private val engine: l, private val view: DesktopGameView, private val host: UiHost) : GameClient, AutoCloseable {
    private val listeners = CopyOnWriteArrayList<GameListener>()
    @Volatile private var state = GameSnapshot()
    private var connector: an? = null
    private var joinCompletion: ((CommandResult) -> Unit)? = null
    private var joinDeadline = 0L
    private var joinGeneration = 0L
    private var paused = false
    private var closed = false
    private val settingsIds = listOf("masterVolume", "musicVolume", "gameVolume", "enableSounds", "renderVsync", "showFps", "mouseSupport", "keyboardSupport", "scrollSpeed", "aiDifficulty")
    private val maps = File("assets/maps/skirmish").let { root ->
        if (root.isDirectory) root.walkTopDown().filter { it.isFile && it.extension == "tmx" }
            .map { GameMap("maps/skirmish/" + it.relativeTo(root).invariantSeparatorsPath, it.nameWithoutExtension) }.toList()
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
            override fun a(id: Int, name: String, text: String, connection: c?) =
                dispatch { emit(GameEvent.Chat(id, name, text)) }
            override fun b(connection: c?, name: String, text: String) =
                dispatch { emit(GameEvent.Notice(name, text)); refresh() }
            override fun c(connection: c?, name: String, text: String) =
                dispatch { emit(GameEvent.Notice(name, text)); refresh() }
            override fun b(connection: c?, message: String) =
                dispatch { emit(GameEvent.Error(message)); finishJoin(CommandResult.Rejected(message)); refresh() }
            override fun a(prompt: ae) = dispatch {
                host.requestTextInput(prompt.b ?: "服务器密码", "") { answer ->
                    dispatch { if (answer == null) prompt.a() else prompt.a(answer) }
                }
            }
            override fun d() = dispatch { refresh() }
        }
        refresh()
    }
    private fun dispatch(action: () -> Unit) = host.post(Runnable { if (!closed) action() })
    override fun snapshot() = state
    override fun subscribe(listener: GameListener): Subscription {
        listeners.add(listener)
        return Subscription { listeners.remove(listener) }
    }
    fun emit(event: GameEvent) { listeners.forEach { it.onEvent(event) } }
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
    private fun execute(command: GameCommand) {
        val net = engine.bX
        when (command) {
            is GameCommand.HostRoom -> {
                check(!net.B) { "请先退出当前房间" }
                net.b("starting new"); net.y = command.playerName.trim().also { require(it.isNotEmpty()) }
                net.n = command.password?.takeIf { it.isNotEmpty() }; net.o = command.useMods; net.q = command.publicRoom
                check(net.b(false)) { "创建房间失败" }
            }
            is GameCommand.JoinServer -> error("连接命令必须使用异步入口")
            GameCommand.CancelJoin -> { connector?.a(); connector = null; net.b("Join cancelled"); finishJoin(CommandResult.Rejected("连接已取消")) }
            is GameCommand.ConfigureRoom -> {
                check(net.C || net.H) { "仅房主可以修改房间" }
                val options = command.options
                require(options.incomeMultiplier.isFinite() && options.incomeMultiplier > 0)
                val config = checkNotNull(net.e()) { "房间配置不可用" }
                config.b = options.mapId.substringAfterLast('/'); config.c = options.startingCredits
                config.d = options.fog; config.g = options.startingUnits; config.f = options.aiDifficulty
                config.h = options.incomeMultiplier; config.i = options.noNukes; config.l = options.sharedControl
                net.a(config)
            }
            is GameCommand.SetPlayerTeam -> {
                val player = requireNotNull(Player.k(command.playerId)) { "玩家不存在" }
                check(net.C || net.H || player === net.z) { "无权修改该玩家" }
                val team = if (command.spectator) -3 else command.team.also { require(it in 0 until Player.c) }
                if (net.C) { if (command.spectator) net.a(player, -3); player.r = team }
                else if (command.spectator) net.a(player, -3, -3) else net.b(player, team)
                net.f(); net.M()
            }
            is GameCommand.KickPlayer -> {
                check(net.C) { "仅房主可以移除玩家" }
                val player = requireNotNull(Player.k(command.playerId)) { "玩家不存在" }
                require(player !== net.z) { "不能移除自己" }; net.e(player)
            }
            GameCommand.StartGame -> { check(net.C) { "仅房主可以开局" }; startRoom() }
            is GameCommand.StartSinglePlayer -> {
                check(!net.B) { "请先退出当前房间" }
                require(command.mapId.startsWith("maps/") && !command.mapId.contains("..")) { "无效地图路径" }
                engine.bv = false; engine.bQ.aiDifficulty = command.difficulty
                check(engine.bQ.save()) { "保存难度设置失败" }
                com.corrodinggames.rts.appFramework.i.a(command.mapId, command.mapId.startsWith("maps/skirmish/"), 4, 0, true, true)
                net.b("starting singleplayer"); net.y = "You"; net.o = true
                check(net.S()) { "创建单机房间失败" }
                val config = checkNotNull(net.e()); config.f = command.difficulty; net.a(config)
                startRoom()
            }
            GameCommand.PauseGame -> { check(hasGame()) { "没有可暂停的游戏" }; paused = true; engine.aq = true }
            GameCommand.ResumeGame -> { check(hasGame()) { "没有可恢复的游戏" }; paused = false; engine.aq = false; engine.a(null, view, false) }
            is GameCommand.LeaveGame -> {
                connector?.a(); connector = null; finishJoin(CommandResult.Rejected("连接已中断"))
                net.b(command.reason); engine.bG = false; engine.aq = false; paused = false; engine.a(null, view, true)
            }
            GameCommand.ReturnToRoom -> { check(net.C) { "仅房主可以返回房间" }; net.ag(); paused = false }
            is GameCommand.SendChat -> { require(command.text.isNotBlank()); check(net.B) { "尚未进入房间" }; if (command.teamOnly) net.l(command.text) else net.m(command.text) }
            is GameCommand.ApplySettings -> {
                require(command.values.keys.all { it in settingsIds }) { "包含不支持的设置" }
                command.values.forEach { (key, value) -> check(engine.bQ.setValueDynamic(key, value)) { "设置失败: $key" } }
                check(engine.bQ.save()) { "保存设置失败" }
                Gdx.graphics.setVSync(engine.bQ.renderVsync)
                engine.X(); com.corrodinggames.rts.gameFramework.h.a.e()
            }
        }
    }
    private fun startRoom() {
        val net = engine.bX
        val map = requireNotNull(net.ay.b).takeIf { it.isNotBlank() } ?: error("请先选择地图")
        // 原版房间页在发送开局包前填入完整路径；协议与地图加载共用这个值。
        net.az = when (net.ay.a) {
            ai.a -> "maps/skirmish/$map"
            ai.b -> "/SD/rusted_warfare_maps/$map"
            ai.c -> null
            else -> error("不支持的地图来源")
        }
        check(net.ae()) { "开局失败" }
    }
    private fun join(command: GameCommand.JoinServer, completion: (CommandResult) -> Unit) {
        check(joinCompletion == null && !engine.bX.B) { "已有连接或房间" }
        require(command.address.isNotBlank() && command.playerName.isNotBlank())
        val net = engine.bX
        net.b("starting new"); net.y = command.playerName.trim(); net.n = command.password
        joinCompletion = completion; joinDeadline = System.nanoTime() + 30_000_000_000L
        val generation = ++joinGeneration
        connector = net.a(command.address, false, Runnable {
            dispatch {
                // 取消、超时或重连后，旧异步回调不能取走新连接。
                if (generation != joinGeneration) return@dispatch
                val current = connector ?: return@dispatch
                connector = null
                if (current.e != null) finishJoin(CommandResult.Rejected(current.e))
                else try { check(net.a(current.g)) { "服务器拒绝连接" } }
                catch (failure: Exception) { finishJoin(CommandResult.Rejected(failure.message ?: failure.toString())) }
                refresh()
            }
        })
        refresh()
    }
    private fun finishJoin(result: CommandResult) {
        joinGeneration++
        val callback = joinCompletion; joinCompletion = null; callback?.invoke(result)
    }
    // 原版加载菜单背景同样会设置 bG，bH 标记其不属于玩家对局。
    private fun hasGame() = engine.bG && !engine.bH
    fun refresh() {
        val net = engine.bX
        // TCP 建连不代表握手完成；服务器分配本地玩家后才报告成功。
        if (joinCompletion != null && net.B && net.z != null) finishJoin(CommandResult.Success)
        if (joinCompletion != null && System.nanoTime() >= joinDeadline) {
            connector?.a(); connector = null; net.b("Join handshake timeout")
            finishJoin(CommandResult.Rejected("等待入房握手超时"))
        }
        val phase = when { closed -> GamePhase.CLOSED; joinCompletion != null -> GamePhase.CONNECTING
            hasGame() -> if (paused) GamePhase.PAUSED else GamePhase.PLAYING
            net.B -> GamePhase.ROOM; else -> GamePhase.MENU }
        val room = if (net.B) net.ay.let { config -> RoomSnapshot(net.C,
            RoomOptions(config.b ?: "", config.c, config.h, config.d, config.g, config.f, config.i, config.l),
            (0 until Player.c).mapNotNull { Player.k(it) }.map { PlayerSnapshot(it.k, it.v ?: "Player", it.r, it === net.z, it.r == -3) }, net.C && !net.aW) } else null
        val settings = settingsIds.map { key ->
            val value = engine.bQ.getValueDynamic(key)
            GameSetting(key, key, value ?: "", if (value == "true" || value == "false") SettingKind.BOOLEAN else SettingKind.NUMBER)
        }
        val next = GameSnapshot(phase, net.y ?: "Player", room, maps, settings, hasGame())
        if (state != next) { state = next; listeners.forEach { it.onSnapshot(next) } }
    }
    override fun close() {
        connector?.a(); connector = null; finishJoin(CommandResult.Rejected("客户端关闭"))
        engine.bX.b("Application closed"); closed = true; refresh(); listeners.clear()
    }
}
