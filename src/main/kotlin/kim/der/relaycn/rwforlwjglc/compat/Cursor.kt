package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW.glfwCreateCursor
import org.lwjgl.glfw.GLFW.glfwDestroyCursor
import org.lwjgl.glfw.GLFWImage
import org.lwjgl.system.MemoryStack
import java.nio.IntBuffer

class Cursor
@Throws(LWJGLException::class)
constructor(
    width: Int,
    height: Int,
    xHotspot: Int,
    yHotspot: Int,
    count: Int,
    pixels: IntBuffer,
    @Suppress("UNUSED_PARAMETER") delays: IntBuffer?,
) {
    private var cursor: Long
    init {
        if (count != 1) {
            throw LWJGLException("Animated native cursors are unsupported")
        }
        cursor = MemoryStack.stackPush().use { stack ->
            val rgba = stack.malloc(width * height * 4)
            for (y in height - 1 downTo 0) {
                for (x in 0 until width) {
                    val argb = pixels[pixels.position() + y * width + x]
                    rgba.put(
                        (argb shr 16).toByte(),
                    ).put((argb shr 8).toByte()).put(argb.toByte()).put((argb shr 24).toByte())
                }
            }
            rgba.flip()
            glfwCreateCursor(GLFWImage.malloc(stack).set(width, height, rgba), xHotspot, height - 1 - yHotspot)
        }
        if (cursor == 0L) {
            throw LWJGLException("Cannot create cursor")
        }
    }
    fun handle(): Long = cursor
    fun destroy() {
        if (cursor != 0L) {
            glfwDestroyCursor(cursor)
            cursor = 0
        }
    }
}
