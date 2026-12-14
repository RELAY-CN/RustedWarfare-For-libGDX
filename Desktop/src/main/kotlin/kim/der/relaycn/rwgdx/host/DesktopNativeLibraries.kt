package kim.der.relaycn.rwgdx.host

import java.io.File
import java.nio.file.Files
import kim.der.relaycn.rwframework.plugin.PluginDeclaration

/** JNI 与原版 com.LibRocket 同属宿主加载器；插件只提供当前平台的库资源。 */
object DesktopNativeLibraries {
    /** 临时切换线程上下文类加载器以查找插件资源，由宿主初始化 LibRocket，退出时恢复原加载器。 */
    @JvmStatic
    fun initializeLibRocket(pluginLoader: ClassLoader) {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = pluginLoader
            Class.forName("com.LibRocket", true, DesktopNativeLibraries::class.java.classLoader)
        } finally {
            thread.contextClassLoader = previous
        }
    }

    /** 由组包后的原版静态初始化调用，依赖库先于 connector 加载。 */
    @JvmStatic
    fun loadLibrary(name: String) {
        require(name == "rocketConnector" || name == "rocketConnector64") { "Unexpected native library: $name" }
        val platform = PluginDeclaration.currentPlatform()
        val libraries = when (platform) {
            "windows-x86_64" -> listOf("freetype.dll", "librocket64.dll", "rocketConnector64.dll")
            "windows-x86" -> listOf("libgcc_s_dw2-1.dll", "zlib1.dll", "freetype6.dll", "libstdc++-6.dll",
                "libRocketCore.dll", "libRocketControls.dll", "libRocketDebugger.dll", "rocketConnector.dll")
            "linux-x86_64" -> listOf("libfreetype.so.6", "libRocketCore.so.1", "libRocketControls.so.1", "libRocketDebugger.so.1", "librocketConnector.so")
            else -> error("Unsupported libRocket platform: $platform")
        }
        val directory = Files.createTempDirectory("rw-librocket-").toFile().apply { deleteOnExit() }
        val loader = Thread.currentThread().contextClassLoader
        for (library in libraries) {
            val resource = "META-INF/natives/librocket/$platform/$library"
            val location = requireNotNull(loader.getResource(resource)) { "Missing bundled libRocket native: $resource" }
            val output = File(directory, library).apply { deleteOnExit() }
            location.openConnection().apply { useCaches = false }.getInputStream().use { source ->
                output.outputStream().use { source.copyTo(it) }
            }
        }
        libraries.forEach { System.load(File(directory, it).absolutePath) }
    }
}
