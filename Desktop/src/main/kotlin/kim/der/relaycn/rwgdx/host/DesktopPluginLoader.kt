package kim.der.relaycn.rwgdx.host

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import kim.der.relaycn.rwframework.plugin.PluginDeclaration

/** 外置同 ID 插件替换嵌套插件；父加载器统一提供 Framework、libGDX 和游戏类。 */
class DesktopPluginLoader(external: List<File>) : AutoCloseable {
    /** 按文件名顺序载入目录下扩展名为 jar 的文件，目录不存在时只使用内置插件。 */
    constructor(directory: File) : this(archives(directory))

    private var extracted: File? = null
    /** 外置插件优先且已排除同 ID 内置插件的类加载器，随本对象关闭。 */
    val loader: URLClassLoader

    init {
        try {
            val bundled = extractBundled()
            val externalDeclarations = external.flatMap(::declarations)
            PluginDeclaration.validate(externalDeclarations)
            val externalIds = externalDeclarations.map { it.descriptor.id }.toSet()
            val retained = bundled.filter { archive ->
                val declaration = declarations(archive).single()
                declaration.descriptor.id !in externalIds
            }
            // 必须从 URL 列表移除被覆盖的 JAR，否则父子资源枚举仍会得到重复声明。
            PluginDeclaration.validate(externalDeclarations + retained.flatMap(::declarations))
            loader = URLClassLoader((external + retained).map { it.toURI().toURL() }.toTypedArray(), javaClass.classLoader)
        } catch (failure: Throwable) {
            try { removeExtracted() } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    private fun extractBundled(): List<File> {
        val prefix = "META-INF/rw-bundled-plugins/"
        val index = javaClass.classLoader.getResource("${prefix}index.txt") ?: return emptyList()
        val names = index.openConnection().apply { useCaches = false }.getInputStream().bufferedReader().use {
            it.readLines().filter(String::isNotBlank)
        }
        require(names.isNotEmpty() && names.distinct().size == names.size &&
            names.all { it.matches(Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*\\.jar")) }) { "Invalid bundled plugin index" }
        val root = Files.createTempDirectory("rw-bundled-plugins-").toFile()
        extracted = root
        return names.map { name ->
            val resource = requireNotNull(javaClass.classLoader.getResource(prefix + name)) {
                "Missing bundled plugin: $name"
            }
            val target = File(root, name)
            resource.openConnection().apply { useCaches = false }.getInputStream().use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            target
        }
    }

    private fun declarations(archive: File): List<PluginDeclaration> {
        val isolated = URLClassLoader(arrayOf(archive.toURI().toURL()), null)
        return (isolated as java.io.Closeable).use { PluginDeclaration.discover(isolated) }
    }

    /** 关闭类加载器并清理临时解包目录。两步均失败时，清理异常附在首个异常上。 */
    // 编译输入中的旧 Android stub 没有 URLClassLoader.close，实际桌面 JVM 从 Java 7 起实现 Closeable。
    override fun close() {
        var failure: Throwable? = null
        try { (loader as java.io.Closeable).close() } catch (error: Throwable) { failure = error }
        try { removeExtracted() } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        failure?.let { throw it }
    }

    private fun removeExtracted() {
        extracted?.let { root ->
            check(root.deleteRecursively()) { "Cannot remove extracted plugins: $root" }
            extracted = null
        }
    }

    /** 提供外置插件目录的定位规则。 */
    companion object {
        private fun archives(directory: File): List<File> {
            if (!directory.exists()) return emptyList()
            require(directory.isDirectory) { "Plugin path is not a directory: $directory" }
            return checkNotNull(directory.listFiles()) { "Cannot list plugins: $directory" }
                .filter { it.isFile && it.extension == "jar" }.sortedBy { it.name }
        }

        /** 默认从实际宿主 JAR 同级查找，启动进程的工作目录不影响发现结果。 */
        fun directory(): File {
            System.getProperty("rw.plugins")?.let { return File(it) }
            val location = File(DesktopPluginLoader::class.java.protectionDomain.codeSource.location.toURI())
            return File(if (location.isFile) location.parentFile else location, "plugins")
        }
    }
}
