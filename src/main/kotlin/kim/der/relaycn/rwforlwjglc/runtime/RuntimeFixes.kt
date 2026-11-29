package kim.der.relaycn.rwforlwjglc.runtime

import com.Element
import com.LibRocket
import kim.der.relaycn.rwforlwjglc.compat.Display
import org.lwjgl.system.Configuration
import org.lwjgl.system.Platform
import java.io.Closeable
import java.io.IOException
import java.io.UncheckedIOException
import java.lang.reflect.Field
import java.nio.file.Files
import java.nio.file.Path

object RuntimeFixes {
    private var focusedInputId: String? = null
    private val audioFields = object : ClassValue<List<Field>>() {
        override fun computeValue(type: Class<*>): List<Field> =
            listOf("bufferOutputStream", "bufferInputStream", "source").map { name ->
                type.getDeclaredField(name).apply { isAccessible = true }
            }
    }

    @JvmStatic
    fun initialize() {
        check(Runtime.version().feature() >= 17) { "The game requires Java 17 or newer" }
        System.getProperty("rw.target")?.let { target ->
            val current = "${Platform.get().name.lowercase()}-${Platform.getArchitecture().name.lowercase()}"
            check(target == current) { "This JAR targets $target but the selected JVM is $current" }
        }
        System.getProperty("rw.openglLibrary")?.let { library ->
            val gallium = Path.of(library).resolveSibling("libgallium_wgl.dll")
            if (Files.isRegularFile(gallium)) {
                System.load(gallium.toString())
            }
            System.load(library)
            Configuration.OPENGL_LIBRARY_NAME.set(library)
            println("[LWJGL3] Explicit OpenGL library: $library")
        }
        println(
            "[LWJGL3] ASM-Framework patches active; Java ${Runtime.version()} at ${System.getProperty("java.home")}",
        )
    }

    @JvmStatic
    fun closeAudioStreams(target: Any) {
        var failure: IOException? = null
        // 先关管道以唤醒阻塞的读线程，最后再关解码源。
        for (field in audioFields.get(target.javaClass)) {
            val resource = field.get(target) as Closeable? ?: continue
            try {
                resource.close()
            } catch (error: IOException) {
                if (failure == null) {
                    failure = error
                } else {
                    failure.addSuppressed(error)
                }
            }
        }
        failure?.let { throw UncheckedIOException(it) }
    }

    @JvmStatic
    fun prepareChatFont(target: Any) {
        val document = (target as LibRocket).activeDocument ?: return
        if (document.documentPath == "battleroom.rml") {
            // libRocket 在文本框首次布局时就要拿到能画中文字的字体。
            document.findByClassName("textinputUnicodeWrap")?.compareAndAddClass("unicodeWasTyped")
        }
    }

    @JvmStatic
    fun focusedChild(child: Element): Element? = if (child.isFocused) child.topLevelFocusedElement else null

    @JvmStatic
    fun renderVisibleUi(rocket: LibRocket) {
        // 关掉最后一个文档后仍要 update 以释放原生节点，此时没有可以绘制的菜单或弹窗。
        if (rocket !is com.corrodinggames.librocket.b || !rocket.b()) {
            rocket.render()
        }
    }

    @JvmStatic
    fun updateIme(target: Any) {
        if (Platform.get() != Platform.WINDOWS) {
            return
        }
        val rocket = target as LibRocket
        // 聊天和存档对话框盖在主文档上，g() 会先取最上层弹窗。
        val document = if (rocket is com.corrodinggames.librocket.b) rocket.g() else rocket.activeDocument
        // libRocket 每次查焦点都会递归进入 JNI。只记 ID，每帧从当前文档取元素，避免持有已销毁的原生节点。
        val previous = focusedInputId?.let { document?.getElementById(it) }
        val focused = if (previous?.isFocused == true) previous else document?.topLevelFocusedElement
        val editable = when (focused?.tagName) {
            "textarea" -> true
            "input" -> when (focused.getAttribute("type", "text")) {
                "text", "password" -> true
                else -> false
            }
            else -> false
        }
        WindowsIme.setEnabled(editable)
        if (focused !== previous || !editable) {
            focusedInputId = if (editable) focused?.id?.takeIf { it.isNotEmpty() } else null
        }
        if (focused == null || !editable || rocket.width <= 0 || rocket.height <= 0) {
            return
        }
        val scaleX = Display.getWidth().toFloat() / rocket.width
        val scaleY = Display.getHeight().toFloat() / rocket.height
        WindowsIme.setCandidatePosition(
            (focused.absoluteLeft * scaleX).toInt(),
            ((focused.absoluteTop + focused.offsetHeight) * scaleY).toInt(),
        )
    }
}
