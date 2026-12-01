package kim.der.relaycn.rwgdx.host

import android.app.Activity
import com.badlogic.gdx.Gdx
import com.corrodinggames.rts.zx.appFramework.LevelSelectActivity
import com.corrodinggames.rts.zx.appFramework.MultiplayerBattleroomActivity
import com.corrodinggames.rts.zx.game.p as Player
import com.corrodinggames.rts.zx.gameFramework.k
import com.corrodinggames.rts.zx.gameFramework.j.ae
import com.corrodinggames.rts.zx.gameFramework.j.at
import kim.der.relaycn.rwframework.ui.*
import java.util.concurrent.CopyOnWriteArrayList

/** 所有引擎变更由 UiHost 串行调度；宿主每帧调用 refresh 更新原版网络状态。 */
class AndroidGameClient(
    private val engine: k,
    private val activity: Activity,
    private val view: AndroidGameView,
    private val host: UiHost
) : GameClient, AutoCloseable {
    private val listeners = CopyOnWriteArrayList<GameListener>()
    @Volatile private var state = GameSnapshot()
    @Volatile private var generation = 0L
    @Volatile private var closed = false
    private var joinCompletion: ((CommandResult) -> Unit)? = null
    private var joinDeadline = 0L
    private var handshakeStarted = false
    private var running = false
    private var paused = false
    private var chatHistory = ""
    private val settingIds = listOf("masterVolume", "musicVolume", "gameVolume", "enableSounds", "showFps", "mouseSupport", "keyboardSupport", "scrollSpeed", "aiDifficulty")
    private val booleanSettings = setOf("enableSounds", "showFps", "mouseSupport", "keyboardSupport")
    private val maps = buildList {
        fun scan(path: String) {
            activity.assets.list(path).orEmpty().sorted().forEach { name ->
                val entry = "$path/$name"
                if (name.endsWith(".tmx", true)) add(GameMap(entry, LevelSelectActivity.convertLevelFileNameForDisplay(name)))
                else if (!name.contains('.')) scan(entry)
            }
        }
        scan("maps")
    }

    init { refresh() }
    override fun snapshot() = state
    override fun subscribe(listener: GameListener): Subscription {
        listeners.add(listener)
        return Subscription { listeners.remove(listener) }
    }

    override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
        host.post(Runnable {
            if (closed) { completion(CommandResult.Rejected("客户端已关闭")); return@Runnable }
            val result = try {
                if (command is GameCommand.JoinServer) { join(command, completion); return@Runnable }
                execute(command)
                refresh()
                CommandResult.Success
            } catch (failure: Exception) {
                Gdx.app.error("AndroidGameClient", "命令失败: ${command.javaClass.simpleName}", failure)
                CommandResult.Rejected(failure.message ?: failure.toString())
            }
            completion(result)
        })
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
                require(maps.any { it.id == value.mapId }) { "地图不存在" }
                require(value.startingCredits in 0..8 && value.fog in 0..2 && value.aiDifficulty in -2..3)
                require(value.startingUnits in 1..5 && value.incomeMultiplier.isFinite() && value.incomeMultiplier > 0)
                val previous = net.aA
                val next = previous.b()
                next.a = at.a; next.b = value.mapId.removePrefix("maps/skirmish/")
                next.c = value.startingCredits; next.d = value.fog; next.f = value.aiDifficulty
                next.g = value.startingUnits; next.h = value.incomeMultiplier
                next.i = value.noNukes; next.l = value.sharedControl
                try { net.aA = next; net.b(); net.n(); net.q() }
                catch (failure: Exception) { net.aA = previous; throw failure }
            }
            is GameCommand.SetPlayerTeam -> {
                check(net.C && !net.aY) { "只能在房间内修改队伍" }
                val player = requireNotNull(Player.i(command.playerId)) { "玩家不存在" }
                check(net.D || player === net.A) { "无权修改此玩家" }
                require(!command.spectator) { "Android 原版未提供公开的观战槽位切换入口" }
                require(command.team in 0 until Player.c) { "无效队伍" }
                if (net.D) { player.s = command.team; net.o(); net.q() }
                else net.b(player, command.team)
            }
            is GameCommand.KickPlayer -> {
                check(net.C && net.D && !net.aY) { "仅房主可在房间内移除玩家" }
                val player = requireNotNull(Player.i(command.playerId)) { "玩家不存在" }
                require(player !== net.A) { "不能移除自己" }; net.d(player)
            }
            GameCommand.StartGame -> {
                check(net.C && net.D && !net.aY) { "仅房主可开始尚未开局的房间" }
                val map = requireNotNull(net.aA.b).takeIf { it.isNotBlank() }
                    ?: error("请先选择地图")
                // 原版 fx.onClick 的公开业务路径；无需创建旧房间 Activity。
                net.aB = when (net.aA.a) {
                    at.a -> "maps/skirmish/$map"
                    at.b -> "/SD/rusted_warfare_maps/$map"
                    at.c -> null
                    else -> error("不支持的地图来源")
                }
                net.q(); net.n()
                check(net.a(null, false)) { "原版引擎拒绝开局" }
            }
            is GameCommand.StartSinglePlayer -> {
                check(!net.C && joinCompletion == null) { "请先退出当前房间或连接" }
                require(maps.any { it.id == command.mapId }) { "地图不存在" }
                require(command.difficulty in -2..3) { "无效难度" }
                val previous = engine.bN.aiDifficulty
                engine.bN.aiDifficulty = command.difficulty
                try {
                    // 原版静态业务方法直接装载地图，不创建旧版 Activity 或 GameView。
                    LevelSelectActivity.loadSinglePlayerMapRaw(command.mapId, command.mapId.startsWith("maps/skirmish/"), 4, 0, true, false)
                    check(engine.bI != null) { "地图未加载" }
                    engine.a(activity, view, false); running = true; paused = false
                } catch (failure: Exception) { engine.bN.aiDifficulty = previous; throw failure }
            }
            GameCommand.PauseGame -> { check(running) { "没有游戏可暂停" }; view.onParentPause(); paused = true }
            GameCommand.ResumeGame -> { check(running) { "没有游戏可恢复" }; engine.a(activity, view, false); paused = false }
            is GameCommand.LeaveGame -> {
                cancelJoin(command.reason); net.b(command.reason); engine.C()
                running = false; paused = false; view.clearTouches()
            }
            GameCommand.ReturnToRoom -> { check(net.C && net.D && net.aY) { "仅房主可结束联网对局" }; net.x() }
            is GameCommand.SendChat -> {
                require(command.text.isNotBlank()) { "消息不能为空" }; check(net.C) { "尚未进入房间" }
                if (command.teamOnly) net.j(command.text) else net.k(command.text)
            }
            is GameCommand.ApplySettings -> applySettings(command.values)
        }
    }

    private fun applySettings(values: Map<String, String>) {
        values.forEach { (key, value) ->
            require(key in settingIds) { "不支持的设置: $key" }
            require(when {
                key in booleanSettings -> value == "true" || value == "false"
                key == "aiDifficulty" -> value.toIntOrNull()?.let { it in -2..3 } == true
                key == "scrollSpeed" -> value.toFloatOrNull()?.let { it.isFinite() && it > 0f } == true
                else -> value.toFloatOrNull()?.let { it.isFinite() && it in 0f..1f } == true
            }) { "无效设置值: $key" }
        }
        val old = values.keys.associateWith { engine.bN.getValueDynamic(it) }
        try {
            values.forEach { (key, value) -> check(engine.bN.setValueDynamic(key, value)) { "设置失败: $key" } }
            check(engine.bN.save()) { "保存设置失败" }
        } catch (failure: Exception) {
            old.forEach { (key, value) ->
                if (!engine.bN.setValueDynamic(key, value)) failure.addSuppressed(IllegalStateException("恢复设置失败: $key"))
            }
            if (!engine.bN.save()) failure.addSuppressed(IllegalStateException("保存恢复设置失败"))
            throw failure
        }
    }

    private fun join(command: GameCommand.JoinServer, completion: (CommandResult) -> Unit) {
        val net = engine.bU
        check(!net.C && joinCompletion == null) { "已有连接或房间" }
        require(command.address.isNotBlank() && command.playerName.isNotBlank()) { "服务器地址和玩家名称不能为空" }
        net.b("starting new"); net.y = command.playerName.trim(); net.n = command.password
        val token = ++generation
        joinCompletion = completion; handshakeStarted = false
        joinDeadline = System.nanoTime() + JOIN_TIMEOUT_NANOS
        Thread({
            try {
                val socket = ae.b(command.address.trim(), false)
                host.post(Runnable {
                    // 取消后的旧 socket 必须关闭，不能污染新连接或重复完成回调。
                    if (closed || token != generation) { socket.close(); return@Runnable }
                    try { check(net.a(socket)) { "服务器拒绝连接" }; handshakeStarted = true }
                    catch (failure: Exception) {
                        socket.close(); net.b("Join failed")
                        finishJoin(CommandResult.Rejected(failure.message ?: failure.toString()))
                    }
                })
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
        ++generation
        if (joinCompletion != null) { engine.bU.b(reason); finishJoin(CommandResult.Rejected(reason)) }
    }

    fun refresh() {
        val net = engine.bU
        if (joinCompletion != null) {
            when {
                net.C && net.A != null -> finishJoin(CommandResult.Success)
                handshakeStarted && !net.C -> cancelJoin("服务器断开连接")
                System.nanoTime() >= joinDeadline -> cancelJoin("等待入房握手超时")
            }
        }
        if (!closed && net.C && net.aY && !running) {
            MultiplayerBattleroomActivity.startGameCommon()
            engine.a(activity, view, false); running = true; paused = false; net.bd = true
        }
        if (running && net.C && !net.aY) { running = false; paused = false }
        val phase = when {
            closed -> GamePhase.CLOSED
            joinCompletion != null -> GamePhase.CONNECTING
            running -> if (paused) GamePhase.PAUSED else GamePhase.PLAYING
            net.C -> GamePhase.ROOM
            else -> GamePhase.MENU
        }
        val room = if (net.C) net.aA.let { config -> RoomSnapshot(net.D,
            RoomOptions(if (config.a == at.a) "maps/skirmish/${config.b.orEmpty()}" else config.b.orEmpty(), config.c, config.h, config.d, config.g, config.f, config.i, config.l),
            (0 until Player.c).mapNotNull { Player.i(it) }.map { PlayerSnapshot(it.l, it.w ?: "Player", it.s, it === net.A, it.s == -3) },
            net.D && !net.aY && !config.b.isNullOrBlank()) } else null
        val settings = settingIds.map { id -> GameSetting(id, id, engine.bN.getValueDynamic(id) ?: "",
            if (id in booleanSettings) SettingKind.BOOLEAN else SettingKind.NUMBER) }
        val next = GameSnapshot(phase, net.y ?: "Player", room, maps, settings, running)
        if (next != state) { state = next; listeners.forEach { it.onSnapshot(next) } }
        // 原版聊天队列为包私有；读取公开文本快照，避免反射或唤起旧版 UI。
        val messages = net.aE.a()
        if (messages != chatHistory) {
            val added = if (messages.startsWith(chatHistory)) messages.removePrefix(chatHistory) else messages
            chatHistory = messages
            if (added.isNotBlank()) listeners.forEach { it.onEvent(GameEvent.Notice("聊天", added.trim())) }
        }
    }

    override fun close() {
        if (closed) return
        closed = true; cancelJoin("客户端关闭"); engine.bU.b("Application closed")
        running = false; paused = false; refresh(); listeners.clear()
    }

    private companion object { const val JOIN_TIMEOUT_NANOS = 30_000_000_000L }
}
