package kim.der.relaycn.rwforlwjglc.runtime

import com.sun.jna.FunctionMapper
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import kim.der.relaycn.rwforlwjglc.compat.Keyboard
import org.lwjgl.glfw.GLFWNativeWin32

/** 将系统输入法的候选窗定位到 libRocket 文本框。 */
object WindowsIme {
    private const val GWLP_WNDPROC = -4
    private const val IACE_DEFAULT = 0x10
    private const val WM_IME_STARTCOMPOSITION = 0x010D
    private const val WM_IME_ENDCOMPOSITION = 0x010E
    private const val WM_IME_COMPOSITION = 0x010F

    // JNA 按方法名查找 DLL 的导出符号。
    @Suppress("ktlint:standard:function-naming")
    interface User32 : StdCallLibrary {
        fun SetWindowLongPtrW(hwnd: Pointer, index: Int, procedure: WindowProc): Pointer?
        fun SetWindowLongPtrW(hwnd: Pointer, index: Int, procedure: Pointer): Pointer?
        fun CallWindowProcW(
            previous: Pointer,
            hwnd: Pointer,
            message: Int,
            wParam: Pointer?,
            lParam: Pointer?,
        ): Pointer?
    }

    @Suppress("ktlint:standard:function-naming")
    interface Imm32 : StdCallLibrary {
        fun ImmAssociateContextEx(hwnd: Pointer, context: Pointer?, flags: Int): Boolean
        fun ImmGetContext(hwnd: Pointer): Pointer?
        fun ImmReleaseContext(hwnd: Pointer, context: Pointer): Boolean
        fun ImmSetCompositionWindow(context: Pointer, form: CompositionForm): Boolean
        fun ImmSetCandidateWindow(context: Pointer, form: CandidateForm): Boolean
    }

    fun interface WindowProc : StdCallLibrary.StdCallCallback {
        fun invoke(hwnd: Pointer, message: Int, wParam: Pointer?, lParam: Pointer?): Pointer?
    }

    @Structure.FieldOrder("x", "y")
    class Point : Structure() {
        @JvmField
        var x = 0

        @JvmField
        var y = 0
    }

    @Structure.FieldOrder("left", "top", "right", "bottom")
    class Rect : Structure() {
        @JvmField
        var left = 0

        @JvmField
        var top = 0

        @JvmField
        var right = 0

        @JvmField
        var bottom = 0
    }

    @Structure.FieldOrder("style", "point", "area")
    class CompositionForm : Structure() {
        @JvmField
        var style = 2

        // CFS_POINT
        @JvmField
        var point = Point()

        @JvmField
        var area = Rect()
    }

    @Structure.FieldOrder("index", "style", "point", "area")
    class CandidateForm : Structure() {
        @JvmField
        var index = 0

        @JvmField
        var style = 0x40

        // CFS_CANDIDATEPOS
        @JvmField
        var point = Point()

        @JvmField
        var area = Rect()
    }

    private val user: User32 by lazy {
        // 32 位 user32 只导出 SetWindowLongW，窗口过程的参数和返回值均为指针宽度。
        val names = FunctionMapper { _, method ->
            if (Native.POINTER_SIZE == 4 && method.name == "SetWindowLongPtrW") "SetWindowLongW" else method.name
        }
        Native.load("user32", User32::class.java, mapOf(Library.OPTION_FUNCTION_MAPPER to names))
    }
    private val imm: Imm32 by lazy { Native.load("imm32", Imm32::class.java) }
    private var hwnd: Pointer? = null
    private var previous: Pointer? = null

    // Win32 持有的是函数指针，恢复旧 WndProc 前要保留 callback 的强引用。
    private var callback: WindowProc? = null
    private var candidateX = 16
    private var candidateY = 32
    private var enabled = false

    @JvmStatic
    fun attach(glfwWindow: Long) {
        val handle = Pointer(GLFWNativeWin32.glfwGetWin32Window(glfwWindow))
        hwnd = handle
        check(imm.ImmAssociateContextEx(handle, null, 0)) { "Cannot initialize Windows IME context" }
        enabled = false
        val procedure = WindowProc { window, message, wParam, lParam ->
            when (message) {
                WM_IME_STARTCOMPOSITION -> {
                    Keyboard.setComposing(true)
                    position()
                }
                WM_IME_COMPOSITION -> position()
            }
            val result = user.CallWindowProcW(checkNotNull(previous), window, message, wParam, lParam)
            if (message == WM_IME_ENDCOMPOSITION) {
                Keyboard.setComposing(false)
            }
            result
        }
        callback = procedure
        previous = checkNotNull(user.SetWindowLongPtrW(handle, GWLP_WNDPROC, procedure)) {
            "Cannot attach Windows IME procedure: ${Native.getLastError()}"
        }
    }

    @JvmStatic
    fun setEnabled(value: Boolean) {
        val handle = hwnd ?: return
        if (enabled == value) {
            return
        }
        check(imm.ImmAssociateContextEx(handle, null, if (value) IACE_DEFAULT else 0)) {
            "Cannot change Windows IME context"
        }
        enabled = value
        if (!value) {
            Keyboard.setComposing(false)
        }
    }

    @JvmStatic
    fun setCandidatePosition(x: Int, y: Int) {
        candidateX = x.coerceAtLeast(0)
        candidateY = y.coerceAtLeast(0)
    }

    private fun position() {
        val handle = hwnd ?: return
        val context = imm.ImmGetContext(handle) ?: return
        try {
            val composition = CompositionForm().apply {
                point.x = candidateX
                point.y = candidateY
            }
            imm.ImmSetCompositionWindow(context, composition)
            val candidate = CandidateForm().apply {
                point.x = candidateX
                point.y = candidateY
            }
            imm.ImmSetCandidateWindow(context, candidate)
        } finally {
            imm.ImmReleaseContext(handle, context)
        }
    }

    @JvmStatic
    fun detach() {
        val handle = hwnd
        val procedure = previous
        if (handle != null && procedure != null) {
            user.SetWindowLongPtrW(handle, GWLP_WNDPROC, procedure)
        }
        hwnd = null
        previous = null
        callback = null
        Keyboard.setComposing(false)
    }
}
