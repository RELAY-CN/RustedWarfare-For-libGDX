package kim.der.relaycn.rwgdx.host

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 文件操作仅接受引擎目录中的直接子文件，拒绝路径、符号链接和隐式覆盖。 */
internal class DesktopGameContentFiles(private val root: File, private val extension: String) {
    private fun File.toPath() = java.nio.file.Paths.get(absolutePath)
    fun name(value: String): String {
        val base = value.removeSuffix(extension)
        require(base.isNotBlank() && base == base.trim() && base.length <= 120 &&
            base.none { it < ' ' || it in "/\\:*?\"<>|" } && !base.endsWith('.') && base != "." && base != "..") { "无效文件名" }
        require(base.substringBefore('.').uppercase() !in setOf("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9")) { "文件名为系统保留名称" }
        return base + extension
    }
    fun resolve(id: String): File {
        require(name(id) == id) { "无效文件标识" }
        val file = File(root, id)
        require(!Files.isSymbolicLink(java.nio.file.Paths.get(file.absolutePath)) && file.canonicalFile.parentFile == root.canonicalFile) { "文件超出内容目录" }
        return file
    }
    fun existing(id: String) = resolve(id).also { require(it.isFile) { "文件已不存在" } }
    fun list(): List<File> {
        if (!root.exists()) return emptyList()
        return checkNotNull(root.listFiles()) { "无法读取目录: $root" }.filter {
            it.isFile && it.name.endsWith(extension) && !Files.isSymbolicLink(java.nio.file.Paths.get(it.absolutePath)) &&
                runCatching { resolve(it.name) }.isSuccess
        }.sortedByDescending { it.lastModified() }
    }
    fun rename(id: String, value: String) {
        val source = existing(id)
        val target = resolve(name(value))
        require(source.name != target.name) { "名称未改变" }
        transfer(source, target, false)
    }
    fun delete(id: String) {
        val source = existing(id)
        val members = listOf(source, sidecar(source))
        transaction(members) { members.filter { it.exists() }.forEach { Files.delete(it.toPath()) } }
    }
    fun publish(stagedId: String, targetId: String, overwrite: Boolean) {
        val source = existing(stagedId)
        require(source.length() > 0L) { "引擎未生成有效存档" }
        val target = resolve(targetId)
        require(source != target) { "临时存档与目标相同" }
        transfer(source, target, overwrite)
    }
    private fun sidecar(file: File): File = File(root, file.name + ".map").also {
        require(!Files.isSymbolicLink(it.toPath()) && it.canonicalFile.parentFile == root.canonicalFile) { "附属地图超出内容目录" }
        require(!it.exists() || it.isFile) { "附属地图不是普通文件" }
    }
    private fun transfer(source: File, target: File, overwrite: Boolean) {
        val sourceMap = sidecar(source)
        val targetMap = sidecar(target)
        require(!target.exists() || target.isFile) { "目标不是普通文件" }
        require(overwrite || (!target.exists() && !targetMap.exists())) { "同名文件或附属地图已存在" }
        transaction(listOf(source, sourceMap, target, targetMap)) {
            val options = if (overwrite) arrayOf(StandardCopyOption.REPLACE_EXISTING) else emptyArray()
            if (sourceMap.exists()) {
                Files.move(sourceMap.toPath(), targetMap.toPath(), *options)
            } else if (overwrite) {
                Files.deleteIfExists(targetMap.toPath())
            }
            Files.move(source.toPath(), target.toPath(), *options)
        }
    }
    private fun transaction(files: List<File>, action: () -> Unit) {
        // 主文件和外置地图必须共同恢复；备份完成前不改动任何原文件。
        val backup = Files.createTempDirectory(root.toPath(), ".content-backup-")
        val originals = files.mapIndexed { index, file -> file to backup.resolve(index.toString()) }
        try {
            originals.filter { it.first.exists() }.forEach { (file, copy) -> Files.copy(file.toPath(), copy) }
        } catch (failure: Exception) {
            throw IllegalStateException("备份失败，原文件未修改；备份目录：$backup", failure)
        }
        try {
            action()
        } catch (failure: Exception) {
            var restoreFailed = false
            originals.forEach { (file, copy) ->
                try {
                    if (Files.exists(copy)) {
                        if (!file.exists() || Files.mismatch(copy, file.toPath()) != -1L) {
                            Files.copy(copy, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        }
                    }
                    else Files.deleteIfExists(file.toPath())
                } catch (restore: Exception) { restoreFailed = true; failure.addSuppressed(restore) }
            }
            if (restoreFailed) {
                throw IllegalStateException("操作失败且恢复不完整，保留备份：$backup", failure)
            }
            originals.forEach { Files.deleteIfExists(it.second) }
            Files.delete(backup)
            throw failure
        }
        originals.forEach { Files.deleteIfExists(it.second) }
        Files.delete(backup)
    }
}
