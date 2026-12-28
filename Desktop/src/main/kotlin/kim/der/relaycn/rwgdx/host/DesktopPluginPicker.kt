package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import kim.der.relaycn.rwgdx.plugin.UiSelection
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.Paths
import java.net.URLClassLoader

/** 选择和导入仅检查声明；界面在 libGDX 启动窗口中呈现。 */
object DesktopPluginPicker {
    private val preferences get() = Gdx.app.getPreferences("rw-plugin-selection")
    private val savedUi get() = preferences.getString("ui").ifEmpty { null }

    /** 显式启动参数只覆盖本次选择。已卸载的偏好由启动页提示用户重新选择。 */
    internal fun initialUi() = System.getProperty("rw.ui") ?: savedUi ?: "rmlui"

    internal fun saveUi(id: String?) {
        val store = preferences
        if (id == null) store.remove("ui") else store.putString("ui", id)
        store.flush()
    }

    internal fun selection(loader: ClassLoader, active: String) =
        UiSelection(PluginDeclaration.discover(loader), active, savedUi, ::saveUi)

    /** 扫描默认目录和内置插件，返回合并后的声明并关闭临时类加载器。 */
    fun scan(): List<PluginDeclaration> = DesktopPluginLoader(DesktopPluginLoader.directory()).use {
        PluginDeclaration.discover(it.loader)
    }

    /** 验证界面与协议选择，保留 legacy 作为内置协议标识。 */
    fun validate(declarations: List<PluginDeclaration>, ui: String, protocol: String) {
        require(declarations.none { "legacy" in it.protocolIds }) { "插件协议与内置 legacy 冲突" }
        PluginDeclaration.select(declarations, ui, protocol.takeUnless { it == "legacy" })
    }

    /** 将单个插件复制到目标目录的临时文件，验证合并后的声明，再按插件 ID 原子替换目标 JAR。 */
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
