package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.Paths
import java.net.URLClassLoader

/** 选择和导入仅检查声明；界面在 libGDX 启动窗口中呈现。 */
object DesktopPluginPicker {
    fun scan(): List<PluginDeclaration> = DesktopPluginLoader(DesktopPluginLoader.directory()).use {
        PluginDeclaration.discover(it.loader)
    }

    fun validate(declarations: List<PluginDeclaration>, ui: String, protocol: String) {
        require(declarations.none { "legacy" in it.protocolIds }) { "插件协议与内置 legacy 冲突" }
        PluginDeclaration.select(declarations, ui, protocol.takeUnless { it == "legacy" })
    }

    fun install(source: File, directory: File) {
        require(source.isFile && source.extension == "jar") { "请选择插件 JAR" }
        check(directory.isDirectory || directory.mkdirs()) { "无法创建插件目录" }
        val temporary = Files.createTempFile(Paths.get(directory.absolutePath), "import-", ".tmp")
        try {
            Files.copy(Paths.get(source.absolutePath), temporary, StandardCopyOption.REPLACE_EXISTING)
            val importedLoader = URLClassLoader(arrayOf(temporary.toUri().toURL()), null)
            val imported = (importedLoader as java.io.Closeable).use { PluginDeclaration.discover(importedLoader).single() }
            val target = File(directory, "${imported.descriptor.id}.jar")
            val files = directory.listFiles().orEmpty().filter { it.extension == "jar" && it != target }
            DesktopPluginLoader(files + temporary.toFile()).use { validation ->
                val prospective = PluginDeclaration.discover(validation.loader)
                PluginDeclaration.validate(prospective)
                require(prospective.none { "legacy" in it.protocolIds }) { "插件协议与内置 legacy 冲突" }
            }
            Files.move(temporary, Paths.get(target.absolutePath), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
    }
}
