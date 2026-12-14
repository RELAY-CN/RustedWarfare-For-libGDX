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

/**
 * 用隐藏 GLFW 窗口模拟离屏缓冲，初始化后恢复调用线程原有的 GL 上下文。
 *
 * @param texture 仅允许 null，直接渲染到纹理需使用 FBO
 * @param share 共享资源的绘图目标，省略时尝试共享主窗口
 * @throws LWJGLException 请求直接绑定纹理或创建离屏上下文失败
 */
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

    /** 按给定尺寸和像素格式创建不直接绑定纹理的离屏缓冲。 */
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
    /** 检查本对象的离屏窗口句柄是否已清空。 */
    fun isBufferLost(): Boolean = window == 0L
    /** 将当前线程的上下文和 GL 函数表切换到离屏窗口。 */
    fun makeCurrent() {
        glfwMakeContextCurrent(window)
        GL.setCapabilities(capabilities)
    }
    /** 撤销离屏资源登记，必要时先切回主窗口。重复调用无效。 */
    fun destroy() {
        if (window != 0L) {
            if (glfwGetCurrentContext() == window) {
                Display.makeCurrent()
            }
            TextureResources.retire(this)
            window = 0
        }
    }
    /** 返回共享上下文所需的隐藏窗口句柄，销毁后为零。 */
    override fun handle(): Long = window

    /** 不提供直接纹理绑定，调用时抛出 [UnsupportedOperationException]。 */
    @Suppress("UNUSED_PARAMETER")
    fun bindTexImage(buffer: Int): Unit = throw UnsupportedOperationException("Use FBO render-to-texture")

    /** 不提供直接纹理解绑定，调用时抛出 [UnsupportedOperationException]。 */
    @Suppress("UNUSED_PARAMETER")
    fun releaseTexImage(buffer: Int): Unit = throw UnsupportedOperationException("Use FBO render-to-texture")
    /** 旧版离屏能力查询入口。 */
    companion object {
        /** 仅声明基本离屏缓冲支持，不声明直接渲染到纹理的能力。 */
        @JvmStatic
        fun getCapabilities(): Int = 1
    }
}
