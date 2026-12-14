package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW
import org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE
import org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
import org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER
import org.lwjgl.glfw.GLFW.GLFW_KEY_LAST
import org.lwjgl.glfw.GLFW.GLFW_KEY_TAB
import org.lwjgl.glfw.GLFW.GLFW_RELEASE
import org.lwjgl.glfw.GLFW.GLFW_REPEAT
import org.lwjgl.glfw.GLFW.glfwSetCharCallback
import org.lwjgl.glfw.GLFW.glfwSetKeyCallback
import java.util.ArrayDeque

/** 物理键维持原版扫描码，文本回调独立接收 IME 提交。 */
object Keyboard {
    private data class Event(val key: Int, val character: Char, val down: Boolean)
    private val events = ArrayDeque<Event>()
    private val down = BooleanArray(256)
    private val glfwToLegacy = IntArray(GLFW_KEY_LAST + 1)
    private val names = arrayOfNulls<String>(256)
    private var current: Event? = null
    private var pending: Event? = null
    private var repeat = false
    private var composing = false

    init {
        val rows =
            arrayOf(
                "ESCAPE:1", "1:2", "2:3", "3:4", "4:5", "5:6", "6:7", "7:8", "8:9", "9:10", "0:11", "MINUS:12",
                "EQUAL:13", "BACKSPACE:14", "TAB:15",
                "Q:16", "W:17", "E:18", "R:19", "T:20", "Y:21", "U:22", "I:23", "O:24", "P:25",
                "LEFT_BRACKET:26", "RIGHT_BRACKET:27", "ENTER:28", "LEFT_CONTROL:29",
                "A:30", "S:31", "D:32", "F:33", "G:34", "H:35", "J:36", "K:37", "L:38", "SEMICOLON:39",
                "APOSTROPHE:40", "GRAVE_ACCENT:41", "LEFT_SHIFT:42", "BACKSLASH:43",
                "Z:44", "X:45", "C:46", "V:47", "B:48", "N:49", "M:50", "COMMA:51", "PERIOD:52", "SLASH:53",
                "RIGHT_SHIFT:54", "KP_MULTIPLY:55", "LEFT_ALT:56", "SPACE:57", "CAPS_LOCK:58",
                "F1:59", "F2:60", "F3:61", "F4:62", "F5:63", "F6:64", "F7:65", "F8:66", "F9:67", "F10:68",
                "NUM_LOCK:69", "SCROLL_LOCK:70",
                "KP_7:71", "KP_8:72", "KP_9:73", "KP_SUBTRACT:74", "KP_4:75", "KP_5:76", "KP_6:77",
                "KP_ADD:78", "KP_1:79", "KP_2:80", "KP_3:81", "KP_0:82", "KP_DECIMAL:83", "F11:87", "F12:88",
                "F13:100", "F14:101", "F15:102", "KP_ENTER:156", "RIGHT_CONTROL:157", "KP_DIVIDE:181",
                "PRINT_SCREEN:183", "RIGHT_ALT:184", "PAUSE:197", "HOME:199", "UP:200", "PAGE_UP:201",
                "LEFT:203", "RIGHT:205", "END:207", "DOWN:208", "PAGE_DOWN:209", "INSERT:210", "DELETE:211",
                "LEFT_SUPER:219", "RIGHT_SUPER:220", "MENU:221",
            )
        for (row in rows) {
            val (name, code) = row.split(':')
            val legacy = code.toInt()
            val key = GLFW::class.java.getField("GLFW_KEY_$name").getInt(null)
            glfwToLegacy[key] = legacy
            names[legacy] = name
        }
    }

    /** 为窗口分别安装 GLFW 物理按键和 Unicode 字符回调。 */
    @JvmStatic
    fun attach(window: Long) {
        glfwSetKeyCallback(window) { _, key, _, action, _ -> acceptKey(key, action) }
        glfwSetCharCallback(window) { _, codepoint -> acceptCodepoint(codepoint) }
    }

    /** 将 GLFW 按键映射到旧扫描码，暂存到下一次回调以便合并文本。组字时只接收已按下键的释放。 */
    @JvmStatic
    fun acceptKey(key: Int, action: Int) {
        flushPending()
        if (key !in glfwToLegacy.indices) {
            return
        }
        val legacy = glfwToLegacy[key]
        if (legacy == 0) {
            return
        }
        if (composing && (action != GLFW_RELEASE || !down[legacy])) {
            return
        }
        if (action == GLFW_REPEAT && !repeat) {
            return
        }
        down[legacy] = action != GLFW_RELEASE
        val character = when (key) {
            GLFW_KEY_ENTER, GLFW_KEY_KP_ENTER -> '\r'
            GLFW_KEY_TAB -> '\t'
            GLFW_KEY_BACKSPACE -> '\b'
            else -> '\u0000'
        }
        pending = Event(legacy, character, action != GLFW_RELEASE)
    }

    /** 将单个 UTF-16 单元与待处理的按下事件合并，其余文本按单元生成键码为零的按下和释放事件。忽略无效码点和控制字符。 */
    @JvmStatic
    fun acceptCodepoint(codepoint: Int) {
        if (!Character.isValidCodePoint(codepoint) || Character.isISOControl(codepoint)) {
            return
        }
        val chars = Character.toChars(codepoint)
        val physical = pending
        if (physical != null && physical.down && chars.size == 1) {
            events.add(Event(physical.key, chars[0], true))
            pending = null
        } else {
            flushPending()
            for (character in chars) {
                events.add(Event(0, character, true))
                events.add(Event(0, character, false))
            }
        }
    }

    /** 把本轮未匹配文本的按键加入事件队列。 */
    @JvmStatic
    fun finishPoll() = flushPending()
    private fun flushPending() {
        pending?.let { events.add(it) }
        pending = null
    }

    /** 取出最早的事件。仅在返回 true 后才能读取当前事件的属性。 */
    @JvmStatic
    fun next(): Boolean {
        current = events.poll()
        return current != null
    }

    /** 当前事件的旧版扫描码，独立文本事件为零。 */
    @JvmStatic
    fun getEventKey(): Int = checkNotNull(current).key

    /** 当前事件携带的 UTF-16 单元，无对应字符时为 NUL。 */
    @JvmStatic
    fun getEventCharacter(): Char = checkNotNull(current).character

    /** 当前事件是按下或重复时为 true，释放时为 false。 */
    @JvmStatic
    fun getEventKeyState(): Boolean = checkNotNull(current).down

    /** 按旧扫描码查询即时按下状态，越界返回 false。 */
    @JvmStatic
    fun isKeyDown(key: Int): Boolean = key in down.indices && down[key]

    /** 返回旧扫描码对应的 GLFW 键名，未映射时为 null。 */
    @JvmStatic
    fun getKeyName(key: Int): String? = names.getOrNull(key)

    /** 控制是否接收 GLFW 的物理键重复事件，字符回调单独处理。 */
    @JvmStatic
    fun enableRepeatEvents(enabled: Boolean) {
        repeat = enabled
    }

    /** 是否已启用物理键重复事件。 */
    @JvmStatic
    fun areRepeatEventsEnabled(): Boolean = repeat

    /** 同步输入法组字状态，开始组字前先提交此前暂存的按键。 */
    @JvmStatic
    fun setComposing(value: Boolean) {
        composing = value
        if (value) {
            flushPending()
        }
    }

    /** 为仍按下的键补发释放事件并退出组字状态，供失焦或窗口销毁时调用。 */
    @JvmStatic
    fun releaseAll() {
        flushPending()
        for (index in down.indices) {
            if (down[index]) {
                events.add(Event(index, '\u0000', false))
            }
        }
        down.fill(false)
        composing = false
    }
}
