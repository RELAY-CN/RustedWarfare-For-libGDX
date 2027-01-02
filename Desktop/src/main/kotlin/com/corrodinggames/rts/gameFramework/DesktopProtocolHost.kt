package com.corrodinggames.rts.gameFramework

import android.graphics.PointF
import com.corrodinggames.rts.appFramework.i as MapLoader
import com.corrodinggames.rts.game.e as HumanPlayer
import com.corrodinggames.rts.game.b.b as GameMap
import com.corrodinggames.rts.game.n as Team
import com.corrodinggames.rts.game.units.am as GameUnit
import com.corrodinggames.rts.game.units.ar as UnitType
import com.corrodinggames.rts.game.units.av as WaypointType
import com.corrodinggames.rts.game.units.y as OrderableUnit
import com.corrodinggames.rts.game.units.a.s as UnitAction
import com.corrodinggames.rts.gameFramework.e as EngineCommand
import com.corrodinggames.rts.gameFramework.l as GameEngine
import com.corrodinggames.rts.gameFramework.s as LoadMode
import kim.der.relaycn.rwframework.protocol.GameProtocolHost.*
import kim.der.relaycn.rwframework.protocol.GameProtocolHost.PlayerAction.Kind
import kim.der.relaycn.rwframework.ui.GameContent
import kim.der.relaycn.rwframework.ui.RoomSnapshot
import kim.der.relaycn.rwgdx.host.DesktopGameClient
import kim.der.relaycn.rwgdx.host.DesktopGameView
import kim.der.relaycn.rwgdx.host.ProtocolGameHost

/** 桌面 1.15 的本地模拟与远端绘制。与原版命令同包，直接读取尚未执行的选中单位列表。 */
internal class DesktopProtocolHost(
    private val engine: GameEngine,
    private val view: DesktopGameView,
    private val client: DesktopGameClient,
) : ProtocolGameHost<GameUnit>(client), GameContent by client {
    override val port get() = engine.bQ.networkPort
    override val mapWidth get() = engine.bL.C
    override val mapHeight get() = engine.bL.D

    override fun loadWorld(room: RoomSnapshot) {
        val options = room.options
        val net = engine.bX
        check(!net.B) { "原版网络仍在使用中" }
        engine.bv = false
        MapLoader.a(options.mapId, true, 0, 0, false, true)
        for (seat in room.players) {
            val team = Team.k(seat.id) ?: HumanPlayer(seat.id)
            team.v = seat.name
            team.r = seat.team
            if (seat.local) engine.bs = team
        }
        // S() 只准备单机配置，载图后自动解除联网标志，不开启原版 TCP/UDP 监听。
        check(net.S()) { "无法建立本地对局" }
        net.ay.apply {
            c = options.startingCredits
            d = options.fog
            f = options.aiDifficulty
            g = options.startingUnits
            h = options.incomeMultiplier
            i = options.noNukes
            l = options.sharedControl
        }
        engine.a(false, LoadMode.b)
        check(engine.bG && engine.bL?.W == true && !net.B) { "协议地图加载失败" }
        engine.bH = false
        engine.a(null, view, false)
        // 1.15 的调试暂停位只阻止模拟，aq 还会禁止指针处理和操作栏绘制。
        engine.bp = !room.localIsHost
        if (!room.localIsHost) {
            if (engine.bL.E) engine.bL.l()
            // 保留地图自带的中立景物，移除所有玩家单位，包括不可选择的单位。
            GameUnit.bE.filterIsInstance<GameUnit>().filterNot { it.t() && it.bX.k < 0 }.forEach { it.a() }
        }
    }

    override fun unloadWorld() {
        engine.bp = false
        engine.cf.a()
        client.leaveProtocolGame()
    }

    override fun units(): List<UnitSnapshot> {
        if (!simulating) return emptyList()
        unitsById.clear()
        val result = ArrayList<UnitSnapshot>()
        for (entry in GameUnit.bE) {
            val unit = entry as GameUnit
            val team = unit.bX ?: continue
            if (unit.ej || unit.bV || unit.cN != null || unit.t() && team.k < 0) continue
            unitsById[unit.eh] = unit
            result += UnitSnapshot(
                unit.eh, unit.r().i(), team.k, unit.eo, unit.ep, unit.eq, unit.cg, unit.cu, unit.cv, unit.cm,
            )
        }
        return result
    }

    override fun visible(player: Int, unit: UnitSnapshot): Boolean {
        val team = Team.k(player) ?: return false
        return unitsById[unit.id]?.d(team) == true
    }

    override fun credits(player: Int) = checkNotNull(Team.k(player)).o

    override fun fogColumns(player: Int): Array<ByteArray>? {
        if (!engine.bL.E) return null
        return checkNotNull(Team.k(player)?.N) { "玩家迷雾尚未建立" }
    }

    override fun applyView(player: Int, credits: Double) {
        checkNotNull(Team.k(player)).o = credits
    }

    override fun fogChanged(x: Int, y: Int) {
        invalidateFogEdges(x, y, engine.bL.M, engine.bL.N)
        GameMap.al.a(x, y, true)
    }

    override fun applyUnit(previous: GameUnit?, state: UnitSnapshot): GameUnit {
        val team = requireNotNull(Team.k(state.owner)) { "单位阵营未入房" }
        val unit = if (previous != null && previous.r().i() == state.type) previous else {
            val type = requireNotNull(UnitType.a(state.type)) { "本机缺少单位类型 ${state.type}" }
            type.a()
        }
        if (unit.bX !== team) unit.e(team)
        unit.eo = state.x
        unit.ep = state.y
        unit.eq = state.height
        unit.cg = state.angle
        unit.cu = state.health
        unit.cv = state.maxHealth
        unit.cm = state.built
        unit.cn = state.built
        return unit
    }

    override fun removeUnit(unit: GameUnit) = unit.a()

    override fun insideMap(x: Float, y: Float) = simulating && x >= 0 && y >= 0 && x < engine.bL.i() && y < engine.bL.j()

    override fun drainActions(): List<PlayerAction> {
        if (!receiving) return emptyList()
        // 原版调试快捷键能切换暂停位。每帧处理输入前重新锁住访客模拟。
        engine.bp = true
        val pending = engine.cf.b
        val actions = pending.mapNotNull { decode(it as EngineCommand) }
        pending.clear()
        return actions
    }

    private fun decode(command: EngineCommand): PlayerAction? {
        if (command.r || command.i !== engine.bs || command.v.isEmpty()) return null
        val units = command.v.map { remoteId(it as GameUnit) ?: return null }
        val point = command.j
        if (point == null) {
            if (command.o) return PlayerAction(Kind.STOP, units)
            if (command.k == UnitAction.i || command.m != null || command.g) return null
            return PlayerAction(Kind.ACTION, units, command.l?.a ?: 0f, command.l?.b ?: 0f,
                action = command.k.a(), queued = command.e)
        }
        val kind = when (point.d()) {
            WaypointType.a -> Kind.MOVE
            WaypointType.b -> Kind.ATTACK
            WaypointType.c -> Kind.BUILD
            WaypointType.d -> Kind.REPAIR
            WaypointType.h -> Kind.ATTACK_MOVE
            WaypointType.j -> Kind.PATROL
            WaypointType.k -> Kind.GUARD
            else -> return null
        }
        val target = point.i()?.let { remoteId(it) ?: return null } ?: 0L
        return PlayerAction(kind, units, point.g(), point.h(), target, point.a()?.i().orEmpty(), command.e)
    }

    override fun issue(player: Int, actors: List<GameUnit>, action: PlayerAction, target: GameUnit?): Boolean {
        val team = Team.k(player) ?: return false
        if (actors.any { it !is OrderableUnit || it.bX !== team || it.bV || it.ej || it.cm < 1f }) return false
        if (target != null && !target.d(team)) return false
        // 直接构造离线命令，避免原版 createCommand 在检查最后一个单位之前就把指令加入队列。
        val command = EngineCommand(engine.cf)
        command.i = team
        command.d = engine.by
        command.e = action.queued
        for (actor in actors) command.a(actor as OrderableUnit)
        when (action.kind) {
            Kind.MOVE, Kind.ATTACK_MOVE, Kind.PATROL -> {
                if (actors.any { it.bI() }) return false
                when (action.kind) {
                    Kind.MOVE -> command.a(action.x, action.y)
                    Kind.ATTACK_MOVE -> command.b(action.x, action.y)
                    else -> command.c(action.x, action.y)
                }
            }
            Kind.ATTACK -> {
                if (target == null || !team.c(target.bX) || actors.any { !(it as OrderableUnit).a(target, false) }) {
                    return false
                }
                command.a(target)
            }
            Kind.REPAIR -> {
                if (target == null || team.c(target.bX) || actors.any { !(it as OrderableUnit).a(target) }) return false
                command.b(target)
            }
            Kind.GUARD -> {
                if (target == null || team.c(target.bX) || actors.any { it === target || it.bI() }) return false
                command.c(target)
            }
            Kind.BUILD, Kind.ACTION -> {
                var selected: UnitAction? = null
                for (actor in actors) {
                    val available = actor.N().filterIsInstance<UnitAction>().firstOrNull {
                        if (action.kind == Kind.BUILD) it.i()?.i() == action.action else it.z().a() == action.action
                    } ?: return false
                    if (!available.r(actor) || !available.b(actor) || !available.a(actor, true)) return false
                    selected = available
                }
                val option = selected ?: return false
                if (action.kind == Kind.BUILD) {
                    if (actors.any { !it.ak() }) return false
                    command.a(action.x, action.y, option.i() ?: return false, 1)
                } else {
                    command.a(option.z(), PointF(action.x, action.y), null)
                }
            }
            Kind.STOP -> command.h()
        }
        if (!command.l()) return false
        engine.cf.b.add(command)
        return true
    }
}
