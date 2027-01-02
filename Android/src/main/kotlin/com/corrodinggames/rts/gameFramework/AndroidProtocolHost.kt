package com.corrodinggames.rts.gameFramework

import android.app.Activity
import android.graphics.PointF
import com.corrodinggames.rts.appFramework.LevelSelectActivity
import com.corrodinggames.rts.game.b.b as GameMap
import com.corrodinggames.rts.game.e as HumanPlayer
import com.corrodinggames.rts.game.p as Team
import com.corrodinggames.rts.game.units.ce as GameUnit
import com.corrodinggames.rts.game.units.cj as UnitType
import com.corrodinggames.rts.game.units.eo as WaypointType
import com.corrodinggames.rts.game.units.bp as OrderableUnit
import com.corrodinggames.rts.game.units.a.s as UnitAction
import com.corrodinggames.rts.gameFramework.e as EngineCommand
import com.corrodinggames.rts.gameFramework.k as GameEngine
import com.corrodinggames.rts.gameFramework.ac as LoadMode
import kim.der.relaycn.rwframework.protocol.GameProtocolHost.*
import kim.der.relaycn.rwframework.protocol.GameProtocolHost.PlayerAction.Kind
import kim.der.relaycn.rwframework.ui.GameContent
import kim.der.relaycn.rwframework.ui.RoomSnapshot
import kim.der.relaycn.rwgdx.host.AndroidGameClient
import kim.der.relaycn.rwgdx.host.AndroidGameView
import kim.der.relaycn.rwgdx.host.ProtocolGameHost

/** Android 1.15 的本地模拟与远端绘制。与原版命令同包，直接读取尚未执行的选中单位列表。 */
internal class AndroidProtocolHost(
    private val engine: GameEngine,
    private val activity: Activity,
    private val view: AndroidGameView,
    private val client: AndroidGameClient,
) : ProtocolGameHost<GameUnit>(client), GameContent by client {
    override val port get() = engine.bN.networkPort
    override val mapWidth get() = engine.bI.D
    override val mapHeight get() = engine.bI.E

    override fun loadWorld(room: RoomSnapshot) {
        val options = room.options
        val net = engine.bU
        check(!net.C) { "原版网络仍在使用中" }
        engine.bs = false
        LevelSelectActivity.loadSinglePlayerMapRaw(options.mapId, true, 0, 0, false, true)
        for (seat in room.players) {
            val team = Team.i(seat.id) ?: HumanPlayer(seat.id)
            team.w = seat.name
            team.s = seat.team
            if (seat.local) engine.bp = team
        }
        // s() 只准备单机配置，载图后自动解除联网标志，不开启原版 TCP/UDP 监听。
        check(net.s()) { "无法建立本地对局" }
        net.aA.apply {
            c = options.startingCredits
            d = options.fog
            f = options.aiDifficulty
            g = options.startingUnits
            h = options.incomeMultiplier
            i = options.noNukes
            l = options.sharedControl
        }
        engine.a(false, LoadMode.b)
        check(engine.bD && engine.bI?.X == true && !net.C) { "协议地图加载失败" }
        engine.bE = false
        engine.a(activity, view, false)
        // 1.15 的调试暂停位只阻止模拟，ap 还会禁止指针处理和操作栏绘制。
        engine.bm = !room.localIsHost
        if (!room.localIsHost) {
            if (engine.bI.F) engine.bI.h()
            // 保留地图自带的中立景物，移除所有玩家单位，包括不可选择的单位。
            GameUnit.bG.filterIsInstance<GameUnit>().filterNot { it.r() && it.bZ.l < 0 }.forEach { it.a() }
        }
    }

    override fun unloadWorld() {
        engine.bm = false
        engine.cc.a()
        client.leaveProtocolGame()
    }

    override fun units(): List<UnitSnapshot> {
        if (!simulating) return emptyList()
        unitsById.clear()
        val result = ArrayList<UnitSnapshot>()
        for (entry in GameUnit.bG) {
            val unit = entry as GameUnit
            val team = unit.bZ ?: continue
            if (unit.el || unit.bX || unit.cP != null || unit.r() && team.l < 0) continue
            unitsById[unit.ej] = unit
            result += UnitSnapshot(
                unit.ej, unit.q().i(), team.l, unit.eq, unit.er, unit.es, unit.ci, unit.cw, unit.cx, unit.co,
            )
        }
        return result
    }

    override fun visible(player: Int, unit: UnitSnapshot): Boolean {
        val team = Team.i(player) ?: return false
        return unitsById[unit.id]?.d(team) == true
    }

    override fun credits(player: Int) = checkNotNull(Team.i(player)).p

    override fun fogColumns(player: Int): Array<ByteArray>? {
        if (!engine.bI.F) return null
        return checkNotNull(Team.i(player)?.Q) { "玩家迷雾尚未建立" }
    }

    override fun applyView(player: Int, credits: Double) {
        checkNotNull(Team.i(player)).p = credits
    }

    override fun fogChanged(x: Int, y: Int) {
        invalidateFogEdges(x, y, engine.bI.N, engine.bI.O)
        GameMap.am.a(x, y)
    }

    override fun applyUnit(previous: GameUnit?, state: UnitSnapshot): GameUnit {
        val team = requireNotNull(Team.i(state.owner)) { "单位阵营未入房" }
        val unit = if (previous != null && previous.q().i() == state.type) previous else {
            val type = requireNotNull(UnitType.a(state.type)) { "本机缺少单位类型 ${state.type}" }
            type.a()
        }
        if (unit.bZ !== team) unit.e(team)
        unit.eq = state.x
        unit.er = state.y
        unit.es = state.height
        unit.ci = state.angle
        unit.cw = state.health
        unit.cx = state.maxHealth
        unit.co = state.built
        unit.cp = state.built
        return unit
    }

    override fun removeUnit(unit: GameUnit) = unit.a()

    override fun insideMap(x: Float, y: Float) = simulating && x >= 0 && y >= 0 && x < engine.bI.f() && y < engine.bI.g()

    override fun drainActions(): List<PlayerAction> {
        if (!receiving) return emptyList()
        // 原版调试快捷键能切换暂停位。每帧处理输入前重新锁住访客模拟。
        engine.bm = true
        val pending = engine.cc.b
        val actions = pending.mapNotNull { decode(it as EngineCommand) }
        pending.clear()
        return actions
    }

    private fun decode(command: EngineCommand): PlayerAction? {
        if (command.s || command.i !== engine.bp || command.w.isEmpty()) return null
        val units = command.w.map { remoteId(it as GameUnit) ?: return null }
        val point = command.j
        if (point == null) {
            if (command.p) return PlayerAction(Kind.STOP, units)
            if (command.k == UnitAction.i || command.m != null || command.g) return null
            return PlayerAction(Kind.ACTION, units, command.l?.x ?: 0f, command.l?.y ?: 0f,
                action = command.k.b, queued = command.e)
        }
        val kind = when (point.a) {
            WaypointType.a -> Kind.MOVE
            WaypointType.b -> Kind.ATTACK
            WaypointType.c -> Kind.BUILD
            WaypointType.d -> Kind.REPAIR
            WaypointType.h -> Kind.ATTACK_MOVE
            WaypointType.j -> Kind.PATROL
            WaypointType.k -> Kind.GUARD
            else -> return null
        }
        val target = point.h?.let { remoteId(it) ?: return null } ?: 0L
        return PlayerAction(kind, units, point.d(), point.e(), target, point.b?.i().orEmpty(), command.e)
    }

    override fun issue(player: Int, actors: List<GameUnit>, action: PlayerAction, target: GameUnit?): Boolean {
        val team = Team.i(player) ?: return false
        if (actors.any { it !is OrderableUnit || it.bZ !== team || it.bX || it.el || it.co < 1f }) return false
        if (target != null && !target.d(team)) return false
        // 直接构造离线命令，避免原版 createCommand 在检查最后一个单位之前就把指令加入队列。
        val command = EngineCommand(engine.cc)
        command.i = team
        command.d = engine.bv
        command.e = action.queued
        for (actor in actors) command.a(actor as OrderableUnit)
        when (action.kind) {
            Kind.MOVE, Kind.ATTACK_MOVE, Kind.PATROL -> {
                if (actors.any { it.bq() }) return false
                when (action.kind) {
                    Kind.MOVE -> command.a(action.x, action.y)
                    Kind.ATTACK_MOVE -> command.b(action.x, action.y)
                    else -> command.c(action.x, action.y)
                }
            }
            Kind.ATTACK -> {
                if (target == null || !team.b(target.bZ) || actors.any { !(it as OrderableUnit).a(target, false) }) {
                    return false
                }
                command.a(target)
            }
            Kind.REPAIR -> {
                if (target == null || team.b(target.bZ) || actors.any { !(it as OrderableUnit).a(target) }) return false
                command.b(target)
            }
            Kind.GUARD -> {
                if (target == null || team.b(target.bZ) || actors.any { it === target || it.bq() }) return false
                command.c(target)
            }
            Kind.BUILD, Kind.ACTION -> {
                var selected: UnitAction? = null
                for (actor in actors) {
                    val available = actor.N().filterIsInstance<UnitAction>().firstOrNull {
                        if (action.kind == Kind.BUILD) it.h()?.i() == action.action else it.z().b == action.action
                    } ?: return false
                    if (!available.o(actor) || !available.b(actor) || !available.a(actor, true)) return false
                    selected = available
                }
                val option = selected ?: return false
                if (action.kind == Kind.BUILD) {
                    if (actors.any { !it.ai() }) return false
                    command.a(action.x, action.y, option.h() ?: return false, 1)
                } else {
                    command.a(option.z(), PointF(action.x, action.y))
                }
            }
            Kind.STOP -> command.p = true
        }
        if (!command.i()) return false
        engine.cc.b.add(command)
        return true
    }
}
