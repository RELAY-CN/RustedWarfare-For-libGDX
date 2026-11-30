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

    @JvmStatic
    fun window(): Long = window

    @JvmStatic
    fun isCreated(): Boolean = window != 0L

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

    @JvmStatic
    fun makeCurrent() {
        glfwMakeContextCurrent(window)
        GL.setCapabilities(capabilities)
    }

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

    @JvmStatic
    fun processMessages() {
        glfwPollEvents()
        Keyboard.finishPoll()
    }

    @JvmStatic
    fun sync(fps: Int) = pacer.sync(if (!isActive()) minOf(if (fps > 0) fps else 30, 30) else fps)

    // 游戏循环在 updateAndRender 之后才交换缓冲区，先显示已经画好的这一帧。
    @JvmStatic
    fun limitAfterSwap(fps: Int) {
        pendingFps = fps
    }

    @JvmStatic
    fun isCloseRequested(): Boolean = closeRequested.also { closeRequested = false }

    @JvmStatic
    fun isActive(): Boolean = window != 0L && focused

    @JvmStatic
    fun isVisible(): Boolean = window != 0L && !iconified

    @JvmStatic
    fun isFullscreen(): Boolean = fullscreen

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

    @JvmStatic
    fun getWidth(): Int = if (window == 0L) getDisplayMode().width else clientWidth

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

    @JvmStatic
    fun setTitle(value: String) {
        title = value
        if (window != 0L) {
            glfwSetWindowTitle(window, value)
        }
    }

    @JvmStatic
    fun setResizable(value: Boolean) {
        resizable = value
        if (window != 0L) {
            glfwSetWindowAttrib(window, GLFW_RESIZABLE, if (value) 1 else 0)
        }
    }

    @JvmStatic
    fun setVSyncEnabled(value: Boolean) {
        vsync = value
        if (window != 0L) {
            glfwSwapInterval(if (value) 1 else 0)
        }
    }

    @JvmStatic
    fun setParent(parent: Canvas?) {
        if (parent != null) {
            throw UnsupportedOperationException("AWT Canvas embedding is unsupported")
        }
    }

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
