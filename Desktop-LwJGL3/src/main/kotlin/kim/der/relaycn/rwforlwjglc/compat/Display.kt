package kim.der.relaycn.rwforlwjglc.compat

import kim.der.relaycn.rwforlwjglc.runtime.TextureResources
import kim.der.relaycn.rwforlwjglc.runtime.WindowsIme
import org.lwjgl.glfw.Callbacks
import org.lwjgl.glfw.GLFW.GLFW_ALPHA_BITS
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MAJOR
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MINOR
import org.lwjgl.glfw.GLFW.GLFW_DECORATED
import org.lwjgl.glfw.GLFW.GLFW_DEPTH_BITS
import org.lwjgl.glfw.GLFW.GLFW_FALSE
import org.lwjgl.glfw.GLFW.GLFW_FOCUSED
import org.lwjgl.glfw.GLFW.GLFW_ICONIFIED
import org.lwjgl.glfw.GLFW.GLFW_RESIZABLE
import org.lwjgl.glfw.GLFW.GLFW_SAMPLES
import org.lwjgl.glfw.GLFW.GLFW_SCALE_TO_MONITOR
import org.lwjgl.glfw.GLFW.GLFW_STENCIL_BITS
import org.lwjgl.glfw.GLFW.GLFW_TRUE
import org.lwjgl.glfw.GLFW.glfwCreateWindow
import org.lwjgl.glfw.GLFW.glfwDefaultWindowHints
import org.lwjgl.glfw.GLFW.glfwDestroyWindow
import org.lwjgl.glfw.GLFW.glfwGetPrimaryMonitor
import org.lwjgl.glfw.GLFW.glfwGetVersionString
import org.lwjgl.glfw.GLFW.glfwGetWindowAttrib
import org.lwjgl.glfw.GLFW.glfwGetWindowSize
import org.lwjgl.glfw.GLFW.glfwInit
import org.lwjgl.glfw.GLFW.glfwMakeContextCurrent
import org.lwjgl.glfw.GLFW.glfwPollEvents
import org.lwjgl.glfw.GLFW.glfwSetErrorCallback
import org.lwjgl.glfw.GLFW.glfwSetWindowAttrib
import org.lwjgl.glfw.GLFW.glfwSetWindowCloseCallback
import org.lwjgl.glfw.GLFW.glfwSetWindowFocusCallback
import org.lwjgl.glfw.GLFW.glfwSetWindowIcon
import org.lwjgl.glfw.GLFW.glfwSetWindowIconifyCallback
import org.lwjgl.glfw.GLFW.glfwSetWindowMonitor
import org.lwjgl.glfw.GLFW.glfwSetWindowShouldClose
import org.lwjgl.glfw.GLFW.glfwSetWindowSize
import org.lwjgl.glfw.GLFW.glfwSetWindowSizeCallback
import org.lwjgl.glfw.GLFW.glfwSetWindowTitle
import org.lwjgl.glfw.GLFW.glfwSwapBuffers
import org.lwjgl.glfw.GLFW.glfwSwapInterval
import org.lwjgl.glfw.GLFW.glfwTerminate
import org.lwjgl.glfw.GLFW.glfwWindowHint
import org.lwjgl.glfw.GLFWErrorCallback
import org.lwjgl.glfw.GLFWImage
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.Platform
import java.awt.Canvas
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.nio.ByteBuffer
import kotlin.math.sqrt

/** 主窗口和 GL 上下文由游戏的渲染线程管理。 */
object Display {
    private var window = 0L
    private var clientWidth = 0
    private var clientHeight = 0
    private var initialized = false
    private var fullscreen = false
    private var resizable = false
    private var vsync = false
    private var closeRequested = false
    private var focused = false
    private var iconified = false
    private var title = "Rusted Warfare"
    private var mode: DisplayMode? = null
    private var errors: GLFWErrorCallback? = null
    private var capabilities: GLCapabilities? = null
    private val pacer = FramePacer()
    private var pendingFps = -1

    /**
     * 首次调用时安装错误回调并初始化 GLFW。
     *
     * @throws IllegalStateException GLFW 初始化失败
     */
    @JvmStatic
    fun initialize() {
        if (initialized) {
            return
        }
        errors = GLFWErrorCallback.createPrint(System.err)
        glfwSetErrorCallback(errors)
        if (!glfwInit()) {
            glfwSetErrorCallback(null)
            errors?.free()
            errors = null
            error("GLFW initialization failed")
        }
        initialized = true
    }

    /** 返回主窗口的 GLFW 句柄，没有窗口时为零。 */
    @JvmStatic
    fun window(): Long = window

    /** 主窗口是否已创建且尚未销毁。 */
    @JvmStatic
    fun isCreated(): Boolean = window != 0L

    /** 读取选定模式。首次查询沿用桌面模式，无显示器时使用 1000 × 733，查询本身不初始化 GLFW。 */
    @JvmStatic
    fun getDisplayMode(): DisplayMode {
        // Main 会提前查询屏幕，不能因此把 GLFW 消息窗口创建在非渲染线程。
        if (mode == null) {
            val screen = desktopScreen()?.displayMode
            mode = if (screen == null) {
                // 无显示器的 Mesa 会话仍能创建窗口。沿用游戏默认窗口大小，稍后由启动参数覆盖。
                println("[LWJGL3] No desktop monitor; starting in a 1000 x 733 window")
                DisplayMode(1000, 733)
            } else {
                DisplayMode(screen.width, screen.height, screen.bitDepth, screen.refreshRate)
            }
        }
        return checkNotNull(mode)
    }

    /** 从 AWT 默认屏幕枚举可用模式，无桌面屏幕时返回空数组。 */
    @JvmStatic
    fun getAvailableDisplayModes(): Array<DisplayMode> = desktopScreen()?.displayModes.orEmpty().map {
        DisplayMode(it.width, it.height, it.bitDepth, it.refreshRate)
    }.toTypedArray()

    private fun desktopScreen(): GraphicsDevice? {
        if (GraphicsEnvironment.isHeadless()) {
            return null
        }
        val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
        return if (environment.screenDevices.isEmpty()) null else environment.defaultScreenDevice
    }

    /** 保存目标模式。已有窗口时立即调整客户区大小或重新应用全屏模式。 */
    @JvmStatic
    fun setDisplayMode(next: DisplayMode) {
        mode = next
        if (window != 0L) {
            if (fullscreen) {
                applyFullscreen()
            } else {
                glfwSetWindowSize(window, next.width, next.height)
                readWindowSize()
            }
        }
    }

    /**
     * 在渲染线程创建主窗口、激活 OpenGL 上下文并安装输入回调。
     *
     * @param pixel 窗口帧缓冲的格式要求
     * @param shared 需要共享资源的上下文所属窗口，传 null 表示独立创建
     * @throws LWJGLException 主窗口已存在、创建失败或窗口初始化失败
     * @throws IllegalStateException GLFW 初始化失败
     */
    @JvmStatic
    @JvmOverloads
    @Throws(LWJGLException::class)
    fun create(pixel: PixelFormat = PixelFormat(), shared: Drawable? = null) {
        if (window != 0L) {
            throw LWJGLException("Display already created")
        }
        initialize()
        hints(pixel)
        glfwWindowHint(GLFW_RESIZABLE, if (resizable) GLFW_TRUE else GLFW_FALSE)
        glfwWindowHint(
            GLFW_DECORATED,
            if (java.lang.Boolean.getBoolean("org.lwjgl.opengl.Window.undecorated")) GLFW_FALSE else GLFW_TRUE,
        )
        val selected = getDisplayMode()
        window = glfwCreateWindow(
            selected.width,
            selected.height,
            title,
            if (fullscreen) glfwGetPrimaryMonitor() else 0,
            shared?.handle() ?: 0,
        )
        if (window == 0L) {
            throw LWJGLException("Cannot create OpenGL window")
        }
        try {
            glfwMakeContextCurrent(window)
            capabilities = GL.createCapabilities()
            glfwSwapInterval(if (vsync) 1 else 0)
            // 鼠标和 IME 使用客户区坐标，高 DPI 下不能用帧缓冲尺寸代替。
            readWindowSize()
            glfwSetWindowSizeCallback(window) { _, width, height ->
                clientWidth = width
                clientHeight = height
            }
            glfwSetWindowCloseCallback(window) { handle ->
                closeRequested = true
                glfwSetWindowShouldClose(handle, false)
            }
            focused = glfwGetWindowAttrib(window, GLFW_FOCUSED) != 0
            iconified = glfwGetWindowAttrib(window, GLFW_ICONIFIED) != 0
            glfwSetWindowIconifyCallback(window) { _, value -> iconified = value }
            glfwSetWindowFocusCallback(window) { _, value ->
                focused = value
                if (!value) {
                    Keyboard.releaseAll()
                    Mouse.releaseAll()
                }
            }
            Keyboard.attach(window)
            Mouse.attach(window)
            if (Platform.get() == Platform.WINDOWS) {
                WindowsIme.attach(window)
            }
            println("[LWJGL3] Java ${System.getProperty("java.version")}, GLFW ${glfwGetVersionString()}")
        } catch (error: Throwable) {
            destroy()
            throw LWJGLException(error)
        }
    }

    /** 重置 GLFW 窗口提示，按给定像素格式请求 OpenGL 2.1 兼容上下文并关闭自动缩放。 */
    @JvmStatic
    fun hints(pixel: PixelFormat) {
        glfwDefaultWindowHints()
        // 原版固定管线和显示列表要求兼容上下文。
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2)
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1)
        glfwWindowHint(GLFW_ALPHA_BITS, pixel.alpha)
        glfwWindowHint(GLFW_DEPTH_BITS, pixel.depth)
        glfwWindowHint(GLFW_STENCIL_BITS, pixel.stencil)
        glfwWindowHint(GLFW_SAMPLES, pixel.samples)
        glfwWindowHint(GLFW_SCALE_TO_MONITOR, GLFW_FALSE)
    }

    /** 将渲染线程从离屏绘制切回主窗口，同时恢复主窗口的 GL 函数表。 */
    @JvmStatic
    fun makeCurrent() {
        glfwMakeContextCurrent(window)
        GL.setCapabilities(capabilities)
    }

    /**
     * 先回收图形资源、交换缓冲区，再执行本帧登记的限帧等待。
     *
     * @param process 是否在等待后处理窗口和键盘事件
     */
    @JvmStatic
    @JvmOverloads
    fun update(process: Boolean = true) {
        if (window != 0L) {
            TextureResources.drain()
            glfwSwapBuffers(window)
        }
        if (pendingFps != -1) {
            sync(pendingFps)
            pendingFps = -1
        }
        if (process) {
            processMessages()
        }
    }

    /** 轮询 GLFW 消息并提交本轮未匹配字符的按键。 */
    @JvmStatic
    fun processMessages() {
        glfwPollEvents()
        Keyboard.finishPoll()
    }

    /** 按目标帧率等待。前台传非正值可取消限帧，后台帧率上限为 30。 */
    @JvmStatic
    fun sync(fps: Int) = pacer.sync(if (!isActive()) minOf(if (fps > 0) fps else 30, 30) else fps)

    // 游戏循环在 updateAndRender 之后才交换缓冲区，先显示已经画好的这一帧。
    /** 为下一次 [update] 登记帧率，后一次请求覆盖前一次，-1 取消本次等待。 */
    @JvmStatic
    fun limitAfterSwap(fps: Int) {
        pendingFps = fps
    }

    /** 读取并清除关闭请求，同一次请求只会被读取一次。 */
    @JvmStatic
    fun isCloseRequested(): Boolean = closeRequested.also { closeRequested = false }

    /** 窗口存在且持有输入焦点时返回 true。 */
    @JvmStatic
    fun isActive(): Boolean = window != 0L && focused

    /** 按窗口是否存在且未最小化判断可见性，不检测遮挡。 */
    @JvmStatic
    fun isVisible(): Boolean = window != 0L && !iconified

    /** 返回请求的全屏状态，创建窗口前也可查询。 */
    @JvmStatic
    fun isFullscreen(): Boolean = fullscreen

    /** 切换主显示器全屏和窗口模式。创建前调用时仅记录选择。 */
    @JvmStatic
    fun setFullscreen(value: Boolean) {
        fullscreen = value
        if (window != 0L) {
            applyFullscreen()
        }
    }
    private fun applyFullscreen() {
        val selected = getDisplayMode()
        glfwSetWindowMonitor(
            window,
            if (fullscreen) glfwGetPrimaryMonitor() else 0,
            80,
            80,
            selected.width,
            selected.height,
            selected.frequency,
        )
        readWindowSize()
    }

    /** 返回客户区逻辑宽度，窗口不存在时取选定模式的宽度。 */
    @JvmStatic
    fun getWidth(): Int = if (window == 0L) getDisplayMode().width else clientWidth

    /** 返回客户区逻辑高度，窗口不存在时取选定模式的高度。 */
    @JvmStatic
    fun getHeight(): Int = if (window == 0L) getDisplayMode().height else clientHeight

    private fun readWindowSize() {
        MemoryStack.stackPush().use { stack ->
            val width = stack.mallocInt(1)
            val height = stack.mallocInt(1)
            glfwGetWindowSize(window, width, height)
            clientWidth = width[0]
            clientHeight = height[0]
        }
    }

    /** 保存标题并同步到已创建的窗口。 */
    @JvmStatic
    fun setTitle(value: String) {
        title = value
        if (window != 0L) {
            glfwSetWindowTitle(window, value)
        }
    }

    /** 设置是否允许用户调整窗口尺寸，创建前后均可调用。 */
    @JvmStatic
    fun setResizable(value: Boolean) {
        resizable = value
        if (window != 0L) {
            glfwSetWindowAttrib(window, GLFW_RESIZABLE, if (value) 1 else 0)
        }
    }

    /** 记录垂直同步设置，已有窗口时将当前上下文的交换间隔设为 1 或 0。 */
    @JvmStatic
    fun setVSyncEnabled(value: Boolean) {
        vsync = value
        if (window != 0L) {
            glfwSwapInterval(if (value) 1 else 0)
        }
    }

    /**
     * 仅接受独立窗口模式。
     *
     * @throws UnsupportedOperationException 传入非空 AWT 画布时抛出
     */
    @JvmStatic
    fun setParent(parent: Canvas?) {
        if (parent != null) {
            throw UnsupportedOperationException("AWT Canvas embedding is unsupported")
        }
    }

    /**
     * 按每个缓冲区的剩余字节数推算正方形 RGBA 图标的边长。
     *
     * @return 提交给 GLFW 的图标数，窗口不存在时为零
     */
    @JvmStatic
    fun setIcon(icons: Array<ByteBuffer>): Int {
        if (window == 0L) {
            return 0
        }
        MemoryStack.stackPush().use { stack ->
            val images = GLFWImage.malloc(icons.size, stack)
            for (index in icons.indices) {
                val side = sqrt((icons[index].remaining() / 4).toDouble()).toInt()
                images.position(index).width(side).height(side).pixels(icons[index])
            }
            images.position(0)
            glfwSetWindowIcon(window, images)
        }
        return icons.size
    }

    /** 在渲染线程释放图形资源、输入回调和主窗口，再关闭音频设备与 GLFW。 */
    @JvmStatic
    fun destroy() {
        pendingFps = -1
        pacer.sync(0)
        if (window != 0L) {
            if (capabilities != null) {
                TextureResources.shutdown()
            }
            WindowsIme.detach()
            Mouse.destroy()
            Keyboard.releaseAll()
            Callbacks.glfwFreeCallbacks(window)
            glfwDestroyWindow(window)
            window = 0
            GL.setCapabilities(null)
            capabilities = null
        }
        AL.destroy()
        if (initialized) {
            glfwTerminate()
            initialized = false
        }
        errors?.let {
            glfwSetErrorCallback(null)
            it.free()
            errors = null
        }
    }
}
