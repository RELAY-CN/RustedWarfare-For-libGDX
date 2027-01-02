package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.protocol.GameProtocol
import kim.der.relaycn.rwframework.protocol.GameProtocolHost
import kim.der.relaycn.rwframework.protocol.GameProtocolHost.*
import kim.der.relaycn.rwframework.ui.*
import java.util.IdentityHashMap

/**
 * 两端共用的协议房间。只有协议插件监听网络，平台按已认证的槽位装载本地地图。
 *
 * 所有房间和单位操作由渲染线程串行执行。客户端用独立映射关联房主 ID 与绘图对象，保留引擎的本地对象 ID。
 *
 * @param U 平台原版单位类型
 * @param base 普通单人和原版联机共用的业务客户端
 */
abstract class ProtocolGameHost<U : Any>(private val base: GameClient) : GameProtocolHost, GameClient by base {
    private var authority: Boolean? = null
    private var room: RoomSnapshot? = null
    private var playing = false
    private val maps by lazy { base.snapshot().maps.filter { it.id.startsWith("maps/skirmish/") } }
    private val remoteIds = IdentityHashMap<U, Long>()
    protected val unitsById = mutableMapOf<Long, U>()
    protected val simulating get() = playing && authority == true
    protected val receiving get() = playing && authority == false

    override fun setAuthority(authoritative: Boolean) {
        authority = authoritative
    }

    override fun snapshot(): GameSnapshot {
        val current = room ?: return base.snapshot()
        val local = current.players.firstOrNull { it.local }
        val state = base.snapshot()
        return state.copy(
            phase = if (playing) GamePhase.PLAYING else GamePhase.ROOM,
            playerName = local?.name ?: state.playerName,
            room = current,
            maps = maps,
            canResume = playing,
        )
    }

    override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) {
        if (authority == null) {
            base.submit(command, completion)
            return
        }
        val result = try {
            check(authority == true) { "仅房主可以管理房间" }
            when (command) {
                is GameCommand.HostRoom -> {
                    check(room == null && base.snapshot().phase == GamePhase.MENU) { "请先退出当前游戏或房间" }
                    require(!command.publicRoom) { "当前协议仅支持直接连接" }
                    val map = checkNotNull(maps.firstOrNull()) { "没有内置遭遇战地图" }
                    room = RoomSnapshot(true, RoomOptions(mapId = map.id), emptyList(), false)
                }
                is GameCommand.ConfigureRoom -> {
                    val current = lobby()
                    validateMap(command.options)
                    room = current.copy(options = command.options)
                }
                is GameCommand.SetPlayerTeam -> {
                    val current = lobby()
                    require(!command.spectator) { "当前协议不支持观战" }
                    require(current.players.any { it.id == command.playerId }) { "玩家不存在" }
                    val team = if (command.team == -1) command.playerId % 2 else command.team
                    require(team in 0 until MAX_TEAMS) { "队伍编号无效" }
                    room = current.copy(players = current.players.map {
                        if (it.id == command.playerId) it.copy(team = team) else it
                    })
                }
                GameCommand.StartGame -> {
                    val current = lobby()
                    check(current.canStart) { "至少需要两位玩家" }
                    start(current.copy(canStart = false))
                }
                GameCommand.ReturnToRoom -> {
                    check(playing) { "游戏尚未开始" }
                    leaveWorld()
                    room = room?.copy(canStart = true)
                }
                else -> error("当前协议不支持此房间操作")
            }
            CommandResult.Success
        } catch (error: IllegalArgumentException) {
            CommandResult.Rejected(error.message ?: "房间参数无效")
        } catch (error: IllegalStateException) {
            CommandResult.Rejected(error.message ?: "房间操作失败")
        }
        completion(result)
    }

    private fun lobby(): RoomSnapshot {
        check(!playing) { "游戏已开始" }
        return checkNotNull(room) { "请先创建房间" }
    }

    private fun validateMap(options: RoomOptions) {
        require(maps.any { it.id == options.mapId }) { "本机没有此遭遇战地图" }
        require(options.startingCredits in 0..8 && options.startingUnits in 1..5 && options.fog in 0..2 &&
            options.aiDifficulty in -2..3 && options.incomeMultiplier in 0.1f..10f) { "房间配置无效" }
    }

    override fun playerJoined(id: Int, name: String) {
        val current = checkNotNull(room)
        check(authority == true)
        if (current.players.any { it.id == id }) return
        check(!playing) { "游戏已开始" }
        require(id in 0 until MAX_TEAMS && name.isNotBlank()) { "玩家信息无效" }
        val players = current.players + PlayerSnapshot(id, name, id % 2, id == 0, false)
        room = current.copy(players = players, canStart = players.size >= 2)
    }

    override fun receiveRoom(room: RoomSnapshot, phase: GamePhase) {
        check(authority == false)
        require(!room.localIsHost && room.players.count { it.local } == 1) { "本地槽位无效" }
        require(phase == GamePhase.ROOM || phase == GamePhase.PLAYING) { "房间阶段无效" }
        validateMap(room.options)
        if (phase == GamePhase.PLAYING) {
            if (playing) {
                require(this.room == room) { "开局后房间信息发生变化" }
            } else {
                start(room)
            }
        } else {
            leaveWorld()
            this.room = room
        }
    }

    private fun start(current: RoomSnapshot) {
        validateMap(current.options)
        try {
            loadWorld(current)
            room = current
            playing = true
        } catch (failure: Exception) {
            try { unloadWorld() } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            throw IllegalStateException(failure.message ?: "地图加载失败", failure)
        }
    }

    private fun leaveWorld() {
        if (!playing) return
        playing = false
        unitsById.clear()
        remoteIds.clear()
        unloadWorld()
    }

    override fun stopSession() {
        authority = null
        room = null
        leaveWorld()
    }

    override fun originalProtocol(): GameProtocol = object : GameProtocol, GameClient by base {
        // 平台持有业务客户端，兼容协议结束后仍需用它显示菜单和启动单人游戏。
        override fun close() = Unit
    }

    override fun fog(player: Int): FogSnapshot {
        check(simulating)
        val cells = ByteArray(mapWidth * mapHeight)
        val columns = fogColumns(player)
        if (columns != null) {
            for (x in 0 until mapWidth) columns[x].copyInto(cells, x * mapHeight, 0, mapHeight)
        }
        return FogSnapshot(mapWidth, mapHeight, cells)
    }

    override fun receiveFrame(frame: PlayerFrame) {
        check(receiving) { "尚未进入远端对局" }
        val fog = frame.fog
        require(fog.width == mapWidth && fog.height == mapHeight && fog.cells.size == mapWidth * mapHeight) {
            "房主地图与本机尺寸不一致"
        }
        val local = checkNotNull(room).players.single { it.local }.id
        val columns = fogColumns(local)
        if (columns != null) {
            for (x in 0 until fog.width) {
                val column = columns[x]
                val offset = x * fog.height
                for (y in 0 until fog.height) {
                    val value = fog.cells[offset + y]
                    if (column[y] == value) continue
                    column[y] = value
                    fogChanged(x, y)
                }
            }
        }
        applyView(local, frame.credits)
        // 完整帧缺失的对象要同时从绘制、选择和指令反查中消失。
        val seen = HashSet<Long>(frame.units.size)
        for (state in frame.units) {
            require(seen.add(state.id)) { "可见帧包含重复单位" }
            val before = unitsById[state.id]
            val unit = applyUnit(before, state)
            if (unit !== before) {
                if (before != null) removeReplica(before)
                unitsById[state.id] = unit
                remoteIds[unit] = state.id
            }
        }
        val iterator = unitsById.entries.iterator()
        while (iterator.hasNext()) {
            val (id, unit) = iterator.next()
            if (id !in seen) {
                removeReplica(unit)
                iterator.remove()
            }
        }
    }

    private fun removeReplica(unit: U) {
        remoteIds.remove(unit)
        removeUnit(unit)
    }

    /** 只接受仍在最新可见帧中的本地绘图对象。 */
    protected fun remoteId(unit: U) = remoteIds[unit]

    override fun execute(player: Int, action: PlayerAction): CommandResult {
        val rejected = CommandResult.Rejected("当前无法执行该操作")
        if (!simulating || action.units.isEmpty() || !insideMap(action.x, action.y)) return rejected
        val actors = action.units.map { unitsById[it] ?: return rejected }
        val target = if (action.target == 0L) null else unitsById[action.target] ?: return rejected
        return if (issue(player, actors, action, target)) CommandResult.Success else rejected
    }

    /** 在游戏线程校验所有单位后一次性入队，拒绝时引擎队列保持原状。 */
    protected abstract fun issue(player: Int, actors: List<U>, action: PlayerAction, target: U?): Boolean

    /** 使用已认证队伍载图，客户端在首个渲染帧前移除地图生成的玩家单位。 */
    protected abstract fun loadWorld(room: RoomSnapshot)

    /** 中止载图或退出对局时释放原版引擎状态。 */
    protected abstract fun unloadWorld()

    /** 当前地图的横向格数。 */
    protected abstract val mapWidth: Int

    /** 当前地图的纵向格数。 */
    protected abstract val mapHeight: Int

    /** 返回引擎原始迷雾列，仅在地图关闭迷雾时返回 null。 */
    protected abstract fun fogColumns(player: Int): Array<ByteArray>?

    /** 只对发生变化的迷雾格通知平台图层重绘。 */
    protected abstract fun fogChanged(x: Int, y: Int)

    /** 原版边缘遮罩取决于周围八格；127 是两端引擎创建缓存时使用的待计算标记。 */
    protected fun invalidateFogEdges(x: Int, y: Int, light: Array<ByteArray>, dark: Array<ByteArray>) {
        val top = maxOf(0, y - 1)
        val bottom = minOf(mapHeight, y + 2)
        for (column in maxOf(0, x - 1) until minOf(mapWidth, x + 2)) {
            light[column].fill(Byte.MAX_VALUE, top, bottom)
            dark[column].fill(Byte.MAX_VALUE, top, bottom)
        }
    }

    /** 同步本地资金。 */
    protected abstract fun applyView(player: Int, credits: Double)

    /** 更新绘图对象，类型变化时创建替代对象。 */
    protected abstract fun applyUnit(previous: U?, state: UnitSnapshot): U

    /** 注销已失去视野或已被替换的绘图对象。 */
    protected abstract fun removeUnit(unit: U)

    private companion object {
        const val MAX_TEAMS = 10
    }
}
