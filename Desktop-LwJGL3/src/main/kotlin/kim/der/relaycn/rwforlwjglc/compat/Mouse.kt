package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW.GLFW_CURSOR
import org.lwjgl.glfw.GLFW.GLFW_CURSOR_DISABLED
import org.lwjgl.glfw.GLFW.GLFW_CURSOR_NORMAL
import org.lwjgl.glfw.GLFW.GLFW_RELEASE
import org.lwjgl.glfw.GLFW.glfwSetCursor
import org.lwjgl.glfw.GLFW.glfwSetCursorPos
import org.lwjgl.glfw.GLFW.glfwSetCursorPosCallback
import org.lwjgl.glfw.GLFW.glfwSetInputMode
import org.lwjgl.glfw.GLFW.glfwSetMouseButtonCallback
import org.lwjgl.glfw.GLFW.glfwSetScrollCallback
import java.util.ArrayDeque

/** 把 GLFW 鼠标回调转成以客户区左下角为原点的旧版事件队列。 */
object Mouse {
    private data class Event(
        val button: Int,
        val down: Boolean,
        val x: Int,
        val y: Int,
        val dx: Int = 0,
        val dy: Int = 0,
        val wheel: Int = 0,
    )
    private val events = ArrayDeque<Event>()
    private val buttons = BooleanArray(16)
    private var current: Event? = null
    private var x = 0.0
    private var y = 0.0
    private var grabbed = false
    private var cursor: Cursor? = null

    /** 安装移动、按键和垂直滚轮回调，事件保留发生时的坐标。 */
    @JvmStatic
    fun attach(window: Long) {
        glfwSetCursorPosCallback(window) { _, nx, ny ->
            val dx = nx.toInt() - x.toInt()
            val dy = y.toInt() - ny.toInt()
            x = nx
            y = ny
            events.add(Event(-1, false, getX(), getY(), dx, dy))
        }
        glfwSetMouseButtonCallback(window) { _, button, action, _ ->
            if (button in buttons.indices) {
                buttons[button] = action != GLFW_RELEASE
            }
            events.add(Event(button, action != GLFW_RELEASE, getX(), getY()))
        }
        glfwSetScrollCallback(window) { _, _, dy ->
            events.add(Event(-1, false, getX(), getY(), wheel = (dy * 120).toInt()))
        }
    }

    /** 取出队首事件。仅在返回 true 后才能读取当前事件的属性。 */
    @JvmStatic
    fun next(): Boolean {
        current = events.poll()
        return current != null
    }

    /** 按最近一次位置更新返回距客户区左边缘的横坐标。 */
    @JvmStatic
    fun getX(): Int = x.toInt()

    /** 按当前客户区高度换算从底部向上的纵坐标。 */
    @JvmStatic
    fun getY(): Int = Display.getHeight() - 1 - y.toInt()

    /** 当前事件入队时的横坐标。 */
    @JvmStatic
    fun getEventX(): Int = checkNotNull(current).x

    /** 当前事件入队时从客户区底部算起的纵坐标。 */
    @JvmStatic
    fun getEventY(): Int = checkNotNull(current).y

    /** 当前移动事件的水平位移，向右为正，其他事件为零。 */
    @JvmStatic
    fun getEventDX(): Int = checkNotNull(current).dx

    /** 当前移动事件的垂直位移，向上为正，其他事件为零。 */
    @JvmStatic
    fun getEventDY(): Int = checkNotNull(current).dy

    /** 当前事件的垂直滚轮增量，每个 GLFW 滚动单位折算为 120。 */
    @JvmStatic
    fun getEventDWheel(): Int = checkNotNull(current).wheel

    /** 当前事件的按钮编号，移动和滚轮事件为 -1。 */
    @JvmStatic
    fun getEventButton(): Int = checkNotNull(current).button

    /** 仅按钮按下事件返回 true。 */
    @JvmStatic
    fun getEventButtonState(): Boolean = checkNotNull(current).down

    /** 查询缓存的按钮状态，超出跟踪范围时返回 false。 */
    @JvmStatic
    fun isButtonDown(button: Int): Boolean = button in buttons.indices && buttons[button]

    /** 返回最近一次请求的光标捕获状态。 */
    @JvmStatic
    fun isGrabbed(): Boolean = grabbed

    /** 在主窗口切换 GLFW 禁用光标模式和普通指针模式。 */
    @JvmStatic
    fun setGrabbed(value: Boolean) {
        grabbed = value
        glfwSetInputMode(Display.window(), GLFW_CURSOR, if (value) GLFW_CURSOR_DISABLED else GLFW_CURSOR_NORMAL)
    }

    /** 按左下角原点设置客户区光标位置，同时更新本地记录。 */
    @JvmStatic
    fun setCursorPosition(nx: Int, ny: Int) {
        x = nx.toDouble()
        y = (Display.getHeight() - 1 - ny).toDouble()
        glfwSetCursorPos(Display.window(), x, y)
    }

    /** 切换原生光标，传 null 恢复默认光标。返回旧光标，由调用方决定是否释放。 */
    @JvmStatic
    fun setNativeCursor(next: Cursor?): Cursor? {
        val old = cursor
        cursor = next
        glfwSetCursor(Display.window(), next?.handle() ?: 0)
        return old
    }

    /** 为失焦时仍按下的按钮补发释放事件。 */
    @JvmStatic
    fun releaseAll() {
        for (index in buttons.indices) {
            if (buttons[index]) {
                buttons[index] = false
                events.add(Event(index, false, getX(), getY()))
            }
        }
    }

    /** 销毁当前光标，清空待处理事件和按钮状态。 */
    @JvmStatic
    fun destroy() {
        cursor?.destroy()
        cursor = null
        events.clear()
        buttons.fill(false)
    }
}
