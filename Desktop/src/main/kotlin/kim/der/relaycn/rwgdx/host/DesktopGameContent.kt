package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.gameFramework.l as GameEngine
import com.corrodinggames.rts.gameFramework.e.a as FileLoader
import com.corrodinggames.rts.gameFramework.ac as InputController
import com.corrodinggames.rts.gameFramework.ad as InputButton
import com.corrodinggames.rts.gameFramework.ag as KeyboardBinding
import com.corrodinggames.rts.gameFramework.i.b as EngineMod
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwframework.ui.GameContentSnapshot.*
import java.util.UUID

/**
 * Desktop 内容服务；仅由 DesktopGameClient 在原客户端队列中调用。
 * official 边界与 Devil 156bb5c 对照：l.ca=gameSaver，y.a=getSaveFile，y.b=saveToFile，
 * y.c=loadFromFile；l.cb=replayEngine，ba.a=getReplayFile，ba.c=loadReplay；
 * l.bZ=modEngine，i.a.k=getAllModList/e=saveSelection/l=reloadModData；
 * l.bT=inputController，ad.e=getSettingsKey，ad.a=addKeyBinding；e.a.h=listDir。
 */
internal class DesktopGameContent(private val engine: GameEngine) {
    @Volatile var snapshot = GameContentSnapshot()
        private set
    private val saves get() = DesktopGameContentFiles(engine.ca.a("probe.rwsave", false).parentFile, ".rwsave")
    private val replays get() = DesktopGameContentFiles(engine.cb.a("probe.replay", false).parentFile, ".replay")
    private val capabilities = setOf(GameContentCapability.SCENARIOS, GameContentCapability.SAVES,
        GameContentCapability.SAVE_GAME, GameContentCapability.LOAD_SAVE, GameContentCapability.RENAME_SAVE,
        GameContentCapability.DELETE_SAVE, GameContentCapability.REPLAYS, GameContentCapability.PLAY_REPLAY,
        GameContentCapability.DELETE_REPLAY, GameContentCapability.MODS, GameContentCapability.CHANGE_MODS,
        GameContentCapability.KEY_BINDINGS, GameContentCapability.CHANGE_KEY_BINDINGS, GameContentCapability.ABOUT)

    fun refresh() {
        val errors = mutableMapOf<GameContentCapability, String>()
        fun <T> scan(capability: GameContentCapability, read: () -> List<T>): List<T> = try { read() }
        catch (failure: Exception) { errors[capability] = failure.message ?: failure.toString(); emptyList() }
        snapshot = GameContentSnapshot(capabilities = capabilities, errors = errors,
            scenarios = scan(GameContentCapability.SCENARIOS) {
                listOf("maps/normal" to ScenarioKind.CAMPAIGN, "maps/skirmish" to ScenarioKind.SKIRMISH,
                    "maps/challenge" to ScenarioKind.CHALLENGE, "maps/survival" to ScenarioKind.CHALLENGE,
                    "maps/skirmish" to ScenarioKind.SANDBOX).flatMap { (root, kind) ->
                    checkNotNull(FileLoader.h(root)) { "无法读取场景目录: $root" }.filter { it.endsWith(".tmx") && '/' !in it && '\\' !in it }
                        .sorted().map { Scenario("${kind.name}:$root/$it", com.corrodinggames.rts.appFramework.i.e(it), kind, "$root/$it") }
                }
            },
            saves = scan(GameContentCapability.SAVES) { saves.list().map { SavedGame(it.name, it.nameWithoutExtension, it.lastModified()) } },
            replays = scan(GameContentCapability.REPLAYS) { replays.list().map { Replay(it.name, it.nameWithoutExtension, it.lastModified()) } },
            mods = scan(GameContentCapability.MODS) { mods().map { Mod(it.e, it.a(), !it.f, it.E > 0 && !it.C,
                it.u.orEmpty(), it.R, it.h) } },
            keyBindings = scan(GameContentCapability.KEY_BINDINGS) { buttons().map { button ->
                KeyBinding(button.e(), button.a, (0..1).map { slot ->
                    (button.a(slot) as? KeyboardBinding)?.takeIf { !it.d() }?.let {
                        KeyStroke(it.c().substringAfterLast('+').uppercase(), it.b and 1 != 0, it.b and 4 != 0, it.b and 2 != 0)
                    }
                })
            } },
            about = About("Rusted Warfare · libGDX", engine.t(), "Rusted Warfare © Corroding Games\nlibGDX 客户端由 RELAY-CN 开发。",
                mapOf("游戏官网" to "https://corrodinggames.com", "客户端源码" to "https://github.com/RELAY-CN/RustedWarfare-For-libGDX")))
    }

    fun execute(request: GameContentRequest) {
        require(request.capability in capabilities) { "宿主尚未实现此操作" }
        when (request) {
            is GameContentRequest.StartScenario -> {
                requireMenu(); require(request.difficulty in -2..3) { "无效难度" }
                val scenario = requireNotNull(snapshot.scenarios.find { it.id == request.scenarioId }) { "场景已不存在" }
                check(FileLoader.i(scenario.mapId)) { "地图文件已不存在" }
                val sandbox = scenario.kind == ScenarioKind.SANDBOX
                val skirmish = scenario.kind == ScenarioKind.SKIRMISH
                request.skirmish?.validateFor(skirmish, sandbox)
                val options = request.skirmish ?: if (sandbox) snapshot.sandboxDefaults else SkirmishOptions()
                engine.bX.b("starting singleplayer"); engine.bv = sandbox
                engine.bQ.aiDifficulty = request.difficulty
                check(engine.bQ.save()) { "保存难度设置失败" }
                com.corrodinggames.rts.appFramework.i.a(scenario.mapId, skirmish || sandbox, options.aiCount,
                    options.alliedAiCount, options.teamedUp, false)
                check(engine.bL != null && engine.bL.W && engine.bG) { "地图加载失败" }
                if (sandbox) {
                    // 与 Root._loadConfigAndStartNewSandboxCommon 保持一致，加载后关闭迷雾并刷新编辑器。
                    engine.bL.E = false; engine.bS.y(); engine.bv = true
                }
            }
            is GameContentRequest.SaveGame -> {
                check(engine.bG && !engine.bH && !engine.cb.j()) { "当前没有可保存的对局" }
                check(!engine.bX.B || engine.bX.C) { "只有房主可以保存联网对局" }
                val files = saves; val target = files.name(request.name)
                require(request.overwrite || !files.resolve(target).exists()) { "同名存档已存在" }
                // 原版保存函数内部处理异常且返回 void，唯一临时文件避免误判旧文件为成功。
                val staged = "pending-${UUID.randomUUID()}.rwsave"
                engine.ca.b(staged, false)
                files.publish(staged, target, request.overwrite)
            }
            is GameContentRequest.LoadSave -> {
                requireMenu(); saves.existing(request.saveId)
                engine.bX.b("loading new save"); engine.bv = false
                check(engine.ca.c(request.saveId, false)) { "存档载入失败，请检查版本及模组" }
            }
            is GameContentRequest.RenameSave -> saves.rename(request.saveId, request.name)
            is GameContentRequest.DeleteSave -> saves.delete(request.saveId)
            is GameContentRequest.PlayReplay -> {
                requireMenu(); replays.existing(request.replayId); engine.bv = false
                check(engine.cb.c(request.replayId)) { "回放载入失败，请检查版本及模组" }
            }
            is GameContentRequest.DeleteReplay -> { check(!engine.cb.i()) { "请先退出正在录制或播放的对局" }; replays.delete(request.replayId) }
            is GameContentRequest.SetModEnabled -> {
                requireMenu(); val mod = requireNotNull(mods().find { it.e == request.modId }) { "模组已不存在" }
                val old = mod.f; mod.f = !request.enabled
                try { engine.bZ.e(); check(engine.bQ.save()) { "保存模组选择失败" } }
                catch (failure: Exception) { mod.f = old; engine.bZ.e(); throw failure }
                mod.h = true
            }
            GameContentRequest.ReloadMods -> { requireMenu(); engine.bZ.l() }
            is GameContentRequest.BindKey -> {
                val button = requireNotNull(buttons().find { it.e() == request.bindingId }) { "按键动作已不存在" }
                require(request.slot in 0..1) { "无效按键槽位" }
                val stroke = request.stroke
                val code = stroke?.let { DesktopKeyboard.bindingCode(it.key) } ?: 0
                val mask = (if (stroke?.control == true) 1 else 0) or (if (stroke?.shift == true) 2 else 0) or (if (stroke?.alt == true) 4 else 0)
                val previous = ArrayList(button.c)
                button.a(code, request.slot, mask, true)
                if (!engine.bQ.save()) { button.c.clear(); button.c.addAll(previous); error("保存按键失败") }
            }
            GameContentRequest.ResetKeyBindings -> {
                val defaults = InputController().al.filterIsInstance<InputButton>().associateBy { it.e() }
                val old = buttons().associateWith { ArrayList(it.c) }
                old.keys.forEach { button -> defaults[button.e()]?.let { button.c.clear(); button.c.addAll(it.c) } }
                if (!engine.bQ.save()) { old.forEach { (button, bindings) -> button.c.clear(); button.c.addAll(bindings) }; error("保存按键失败") }
            }
            else -> error("宿主尚未实现此操作")
        }
        refresh()
    }
    private fun requireMenu() { check(!engine.bX.B && (!engine.bG || engine.bH)) { "请先退出当前对局或房间" } }
    private fun mods() = engine.bZ.k().filterIsInstance<EngineMod>()
    private fun buttons() = engine.bT.al.filterIsInstance<InputButton>().filter { it.b && !it.d() }
}
