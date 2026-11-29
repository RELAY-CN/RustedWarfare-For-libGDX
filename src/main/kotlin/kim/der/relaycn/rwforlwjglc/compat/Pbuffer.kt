package kim.der.relaycn.rwforlwjglc.compat

import kim.der.relaycn.rwforlwjglc.runtime.TextureResources
import org.lwjgl.glfw.GLFW.GLFW_FALSE
import org.lwjgl.glfw.GLFW.GLFW_VISIBLE
import org.lwjgl.glfw.GLFW.glfwCreateWindow
import org.lwjgl.glfw.GLFW.glfwDestroyWindow
import org.lwjgl.glfw.GLFW.glfwGetCurrentContext
import org.lwjgl.glfw.GLFW.glfwMakeContextCurrent
import org.lwjgl.glfw.GLFW.glfwWindowHint
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities

class Pbuffer
@Throws(LWJGLException::class)
constructor(
    width: Int,
    height: Int,
    pixel: PixelFormat,
    texture: RenderTexture?,
    share: Drawable?,
) : Drawable {
    private var window: Long
    private val capabilities: GLCapabilities

    @Throws(LWJGLException::class)
    constructor(width: Int, height: Int, pixel: PixelFormat, share: Drawable?) : this(width, height, pixel, null, share)

    init {
        if (texture != null) {
            throw LWJGLException("Direct pbuffer texture binding is unavailable; use FBO")
        }
        Display.initialize()
        Display.hints(pixel)
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        window = glfwCreateWindow(width, height, "offscreen", 0, share?.handle() ?: Display.window())
        if (window == 0L) {
            throw LWJGLException("Cannot create shared offscreen context")
        }
        val old = glfwGetCurrentContext()
        val previous = if (old != 0L) GL.getCapabilities() else null
        try {
            glfwMakeContextCurrent(window)
            capabilities = GL.createCapabilities()
        } catch (error: Throwable) {
            glfwDestroyWindow(window)
            window = 0
            throw LWJGLException(error)
        } finally {
            // 临时上下文初始化失败也必须恢复调用者的 GL 状态。
            glfwMakeContextCurrent(old)
            GL.setCapabilities(previous)
        }
        TextureResources.trackWindow(this, window)
    }
    fun isBufferLost(): Boolean = window == 0L
    fun makeCurrent() {
        glfwMakeContextCurrent(window)
        GL.setCapabilities(capabilities)
    }
    fun destroy() {
        if (window != 0L) {
            if (glfwGetCurrentContext() == window) {
                Display.makeCurrent()
            }
            TextureResources.retire(this)
            window = 0
        }
    }
    override fun handle(): Long = window

    @Suppress("UNUSED_PARAMETER")
    fun bindTexImage(buffer: Int): Unit = throw UnsupportedOperationException("Use FBO render-to-texture")

    @Suppress("UNUSED_PARAMETER")
    fun releaseTexImage(buffer: Int): Unit = throw UnsupportedOperationException("Use FBO render-to-texture")
    companion object {
        @JvmStatic
        fun getCapabilities(): Int = 1
    }
}
