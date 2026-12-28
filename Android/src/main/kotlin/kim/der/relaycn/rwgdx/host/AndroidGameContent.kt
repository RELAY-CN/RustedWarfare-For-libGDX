package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.appFramework.LoadLevelActivity
import com.corrodinggames.rts.appFramework.ReplaySelectActivity
import com.corrodinggames.rts.gameFramework.aj
import com.corrodinggames.rts.gameFramework.e.a as Storage
import com.corrodinggames.rts.gameFramework.k
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwframework.ui.GameContentCapability.*
import kim.der.relaycn.rwframework.ui.GameContentSnapshot.*
import java.io.File
import java.util.UUID

/** Android 1.15 的原版符号仅在此适配：aj 为存档，bY 为回放，Storage 保留 SAF 支持。 */
internal class AndroidGameContent(
    private val engine: k,
    maps: List<GameMap>,
    private val startMap: (Scenario, GameContentRequest.StartScenario) -> Unit,
    private val requireIdle: () -> Unit,
    private val requireSaveable: () -> Unit,
    private val resumeLoaded: () -> Unit,
) {
    private val scenarios = buildList {
        for (map in maps) {
            val kind = when {
                map.id.startsWith("maps/skirmish/") -> ScenarioKind.SKIRMISH
                map.id.startsWith("maps/challenge/") || map.id.startsWith("maps/survival/") -> ScenarioKind.CHALLENGE
                else -> ScenarioKind.CAMPAIGN
            }
            add(Scenario(map.id, map.title, kind, map.id))
            // APK 沿用遭遇战地图，场景标识区分两种开局，资源路径保持不变。
            if (kind == ScenarioKind.SKIRMISH) add(Scenario("SANDBOX:${map.id}", map.title, ScenarioKind.SANDBOX, map.id))
        }
    }
    @Volatile var snapshot = GameContentSnapshot(
        capabilities = setOf(SCENARIOS, SAVES, SAVE_GAME, LOAD_SAVE, RENAME_SAVE, DELETE_SAVE,
            REPLAYS, PLAY_REPLAY, DELETE_REPLAY, ABOUT), scenarios = scenarios,
        sandboxDefaults = SkirmishOptions(3, 1),
        about = About("Rusted Warfare · libGDX", engine.l(),
            "Rusted Warfare © Corroding Games。此客户端使用原版 1.15 游戏引擎与资源。",
            mapOf("游戏官网" to "https://corrodinggames.com/rusted_warfare")))
        private set

    init { refresh() }

    fun refresh() {
        val errors = mutableMapOf<GameContentCapability, String>()
        fun <T> directory(capability: GameContentCapability, scan: () -> List<T>): List<T> = try {
            scan()
        } catch (failure: Exception) {
            errors[capability] = failure.message ?: failure.toString()
            emptyList()
        }
        val saves = directory(SAVES) {
            saveNames().map { SavedGame(it, LoadLevelActivity.convertDataFileNameForDisplay(it), modified(aj.a(it, false))) }
        }
        val replays = directory(REPLAYS) {
            replayNames().map { Replay(it, LoadLevelActivity.convertDataFileNameForDisplay(it), modified(engine.bY.a(it, false))) }
        }
        snapshot = snapshot.copy(saves = saves, replays = replays, errors = errors)
    }

    fun execute(request: GameContentRequest) {
        require(request.capability in snapshot.capabilities) { "Android 宿主尚不支持此操作" }
        when (request) {
            is GameContentRequest.StartScenario -> {
                requireIdle()
                val scenario = scenarios.singleOrNull { it.id == request.scenarioId } ?: error("场景不存在")
                startMap(scenario, request)
            }
            is GameContentRequest.SaveGame -> {
                requireSaveable()
                val name = saveName(request.name)
                val target = aj.a(name, false)
                check(request.overwrite || (!exists(target) && !exists(File(target.path + ".map")))) { "同名存档或附属地图已存在" }
                // 原版吞掉 IO 错误；唯一临时文件防止旧存档被误认为本次保存结果。
                val staged = "pending-${UUID.randomUUID()}.rwsave"
                aj.b(staged, false)
                val source = aj.a(staged, false)
                check(exists(source) && Storage.a(source).use { it.read() != -1 }) { "存档写入失败，请检查存储权限和空间" }
                transferFiles(source, target, request.overwrite)
            }
            is GameContentRequest.LoadSave -> {
                requireIdle()
                val name = existing(request.saveId, saveNames())
                engine.bU.b("loading new save")
                check(engine.bX.c(name, false)) { "原版引擎无法读取此存档" }
                resumeLoaded()
            }
            is GameContentRequest.RenameSave -> {
                requireIdle()
                val old = existing(request.saveId, saveNames())
                val next = saveName(request.name)
                transferFiles(aj.a(old, false), aj.a(next, false), false)
            }
            is GameContentRequest.DeleteSave -> {
                requireIdle()
                val name = existing(request.saveId, saveNames())
                deleteFiles(aj.a(name, false))
            }
            is GameContentRequest.PlayReplay -> {
                requireIdle()
                val name = existing(request.replayId, replayNames())
                check(engine.bY.b(name)) { "回放读取失败，可能存在版本或模组不兼容" }
                resumeLoaded()
            }
            is GameContentRequest.DeleteReplay -> {
                requireIdle()
                val name = existing(request.replayId, replayNames())
                deleteFiles(engine.bY.a(name, false))
            }
            else -> error("Android 宿主尚不支持此操作")
        }
    }

    private fun saveNames() = entries(LoadLevelActivity.getGameSaves(), "/SD/rustedWarfare/saves/")
    private fun replayNames() = entries(ReplaySelectActivity.getGameSaves(), "/SD/rustedWarfare/replays/")
    private fun entries(names: Array<String>?, path: String): List<String> {
        if (names == null) {
            check(!Storage.f(path)) { "目录无法读取，请检查存储权限：$path" }
            return emptyList()
        }
        return names.filter { name -> isSafeName(Storage.q(name)) }.toList()
    }
    private fun existing(id: String, entries: List<String>): String {
        require(id in entries && isSafeName(Storage.q(id))) { "条目已不存在或标识无效" }
        return id
    }
    private fun modified(file: File) = Storage.n(file.path).takeIf { it > 0 }
    companion object {
        private fun exists(file: File) = Storage.i(file.path)
        internal fun transferFiles(source: File, target: File, overwrite: Boolean) {
            require(source != target) { "名称未改变" }
            check(exists(source)) { "文件已不存在" }
            val sourceMap = File(source.path + ".map")
            val targetMap = File(target.path + ".map")
            check(overwrite || (!exists(target) && !exists(targetMap))) { "同名存档或附属地图已存在" }
            transaction(listOf(source, sourceMap, target, targetMap)) {
                if (overwrite) {
                    listOf(target, targetMap).filter { exists(it) }.forEach { check(Storage.b(it)) { "无法替换：$it" } }
                }
                if (exists(sourceMap)) check(Storage.b(sourceMap, targetMap)) { "附属地图改名失败" }
                check(Storage.b(source, target)) { "存档改名失败" }
            }
        }
        internal fun deleteFiles(source: File) {
            check(exists(source)) { "文件已不存在" }
            val files = listOf(source, File(source.path + ".map"))
            transaction(files) { files.filter { exists(it) }.forEach { check(Storage.b(it)) { "删除失败：$it" } } }
        }
        private fun copy(source: File, target: File) {
            checkNotNull(Storage.a(source)) { "无法读取：$source" }.use { input ->
                checkNotNull(Storage.a(target, false)) { "无法写入：$target" }.use { output -> input.copyTo(output) }
            }
        }
        private fun transaction(files: List<File>, action: () -> Unit) {
            // 通过原版 Storage 读写备份，保留 SAF 存储支持，附件失败时恢复整个文件对。
            val token = UUID.randomUUID()
            val backups = files.filter { exists(it) }.mapIndexed { index, file ->
                file to File(file.parentFile, ".content-backup-$token-$index")
            }
            try { backups.forEach { (file, backup) -> copy(file, backup) } }
            catch (failure: Exception) { throw IllegalStateException("备份失败，原文件未修改：$token", failure) }
            try { action() }
            catch (failure: Exception) {
                var restoreFailed = false
                files.forEach { file ->
                    try {
                        val backup = backups.find { it.first == file }?.second
                        if (backup != null) copy(backup, file)
                        else if (exists(file)) check(Storage.b(file)) { "无法清理：$file" }
                    } catch (restore: Exception) { restoreFailed = true; failure.addSuppressed(restore) }
                }
                if (restoreFailed) throw IllegalStateException("恢复不完整，保留备份：$token", failure)
                backups.forEach { check(Storage.b(it.second)) { "无法清理备份：${it.second}" } }
                throw failure
            }
            backups.forEach { check(Storage.b(it.second)) { "无法清理备份：${it.second}" } }
        }
        internal fun isSafeName(name: String): Boolean = name.isNotBlank() && name.length <= 180 &&
            name != "." && name != ".." && name == name.trim() && !name.endsWith('.') &&
            name.none { it.code < 32 || it in "/\\:*?\"<>|" }
        internal fun saveName(name: String): String {
            require(isSafeName(name)) { "名称无效：不能包含路径、控制字符或结尾空格/点" }
            return if (name.endsWith(".rwsave")) name else "$name.rwsave"
        }
    }
}
