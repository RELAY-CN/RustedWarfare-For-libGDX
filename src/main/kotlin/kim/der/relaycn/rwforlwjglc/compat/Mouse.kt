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

    @JvmStatic
    fun next(): Boolean {
        current = events.poll()
        return current != null
    }

    @JvmStatic
    fun getX(): Int = x.toInt()

    @JvmStatic
    fun getY(): Int = Display.getHeight() - 1 - y.toInt()

    @JvmStatic
    fun getEventX(): Int = checkNotNull(current).x

    @JvmStatic
    fun getEventY(): Int = checkNotNull(current).y

    @JvmStatic
    fun getEventDX(): Int = checkNotNull(current).dx

    @JvmStatic
    fun getEventDY(): Int = checkNotNull(current).dy

    @JvmStatic
    fun getEventDWheel(): Int = checkNotNull(current).wheel

    @JvmStatic
    fun getEventButton(): Int = checkNotNull(current).button

    @JvmStatic
    fun getEventButtonState(): Boolean = checkNotNull(current).down

    @JvmStatic
    fun isButtonDown(button: Int): Boolean = button in buttons.indices && buttons[button]

    @JvmStatic
    fun isGrabbed(): Boolean = grabbed

    @JvmStatic
    fun setGrabbed(value: Boolean) {
        grabbed = value
        glfwSetInputMode(Display.window(), GLFW_CURSOR, if (value) GLFW_CURSOR_DISABLED else GLFW_CURSOR_NORMAL)
    }

    @JvmStatic
    fun setCursorPosition(nx: Int, ny: Int) {
        x = nx.toDouble()
        y = (Display.getHeight() - 1 - ny).toDouble()
        glfwSetCursorPos(Display.window(), x, y)
    }

    @JvmStatic
    fun setNativeCursor(next: Cursor?): Cursor? {
        val old = cursor
        cursor = next
        glfwSetCursor(Display.window(), next?.handle() ?: 0)
        return old
    }

    @JvmStatic
    fun releaseAll() {
        for (index in buttons.indices) {
            if (buttons[index]) {
                buttons[index] = false
                events.add(Event(index, false, getX(), getY()))
            }
        }
    }

    @JvmStatic
    fun destroy() {
        cursor?.destroy()
        cursor = null
        events.clear()
        buttons.fill(false)
    }
}
