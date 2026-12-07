package kim.der.relaycn.rwgdx.host

import java.io.File
import java.net.URLClassLoader

/** 外部插件置于安装目录 plugins；父加载器统一提供 Framework、libGDX 和游戏类。 */
class DesktopPluginLoader(directory: File) : AutoCloseable {
    private val jars = if (directory.exists()) {
        require(directory.isDirectory) { "Plugin path is not a directory: $directory" }
        checkNotNull(directory.listFiles()) { "Cannot list plugins: $directory" }
            .filter { it.isFile && it.extension == "jar" }.sortedBy { it.name }
    } else emptyList()
    val loader = URLClassLoader(jars.map { it.toURI().toURL() }.toTypedArray(), javaClass.classLoader)
    // 编译输入中的旧 Android stub 没有 URLClassLoader.close，实际桌面 JVM 从 Java 7 起实现 Closeable。
    override fun close() = (loader as java.io.Closeable).close()

    companion object {
        /** 默认从实际宿主 JAR 同级查找，启动进程的工作目录不影响发现结果。 */
        fun directory(): File {
            System.getProperty("rw.plugins")?.let { return File(it) }
            val location = File(DesktopPluginLoader::class.java.protectionDomain.codeSource.location.toURI())
            return File(if (location.isFile) location.parentFile else location, "plugins")
        }
    }
}
