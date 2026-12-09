package kim.der.relaycn.rwgdx.rmlui

import java.io.File
import java.nio.file.Files
import kim.der.relaycn.rwframework.plugin.PluginDeclaration

/** JNI 只传值与资源句柄；原生端不持有引擎对象，所有调用限定在同一渲染线程。 */
object RmlNative {
    init {
        val path = System.getProperty("rw.rmlui.library")
        when {
            path != null -> System.load(path)
            System.getProperty("java.vm.name").contains("Dalvik", ignoreCase = true) -> System.loadLibrary("rw_rmlui")
            else -> {
                val platform = when (val current = PluginDeclaration.currentPlatform()) {
                    "windows-x86" -> "win-x86"
                    "windows-x86_64" -> "win-x64"
                    "linux-x86_64" -> "linux-x64"
                    "linux-arm" -> "linux-arm"
                    "linux-arm64" -> "linux-arm64"
                    "macos-x86_64" -> "macos-x64"
                    "macos-arm64" -> "macos-arm64"
                    else -> error("Unsupported RmlUi desktop platform: $current")
                }
                val name = when {
                    platform.startsWith("win-") -> "rw_rmlui.dll"
                    platform.startsWith("macos-") -> "librw_rmlui.dylib"
                    else -> "librw_rmlui.so"
                }
                val resource = "/META-INF/natives/$platform/$name"
                // 只加载插件随包携带的 native，临时目录隔离不同插件版本。
                val location = requireNotNull(RmlNative::class.java.getResource(resource)) {
                    "Missing bundled RmlUi native: $resource; install the $platform desktop plugin JAR"
                }
                location.openConnection().apply { useCaches = false }.getInputStream().use {
                    val directory = Files.createTempDirectory("rw-rmlui-").toFile().apply { deleteOnExit() }
                    val library = File(directory, name).apply { deleteOnExit() }
                    library.outputStream().use { output -> it.copyTo(output) }
                    System.load(library.absolutePath)
                }
            }
        }
    }
    @JvmStatic external fun create(callbacks: RmlCallbacks, font: ByteArray, width: Int, height: Int, density: Float): Long
    @JvmStatic external fun loadDocumentPath(handle: Long, path: String)
    @JvmStatic external fun getAttribute(handle: Long, id: String, name: String): String?
    @JvmStatic external fun setAttribute(handle: Long, id: String, name: String, value: String)
    @JvmStatic external fun getInnerRml(handle: Long, id: String): String?
    @JvmStatic external fun setInnerRml(handle: Long, id: String, value: String)
    @JvmStatic external fun escape(handle: Long): Boolean
    @JvmStatic external fun render(handle: Long)
    @JvmStatic external fun resize(handle: Long, width: Int, height: Int, density: Float)
    @JvmStatic external fun pointerMove(handle: Long, x: Int, y: Int): Boolean
    @JvmStatic external fun pointerButton(handle: Long, button: Int, down: Boolean): Boolean
    @JvmStatic external fun scroll(handle: Long, x: Float, y: Float): Boolean
    @JvmStatic external fun key(handle: Long, keyCode: Int, down: Boolean): Boolean
    @JvmStatic external fun text(handle: Long, text: String): Boolean
    @JvmStatic external fun destroy(handle: Long)
}
