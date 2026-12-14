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
    /** 供 JNA 安装、恢复和转发 Unicode 窗口过程的 User32 接口。 */
    @Suppress("ktlint:standard:function-naming")
    interface User32 : StdCallLibrary {
        /** 安装回调并返回原窗口过程地址，供后续转发和恢复。 */
        fun SetWindowLongPtrW(hwnd: Pointer, index: Int, procedure: WindowProc): Pointer?
        /** 用此前保存的函数指针还原窗口过程，返回被替换的地址。 */
        fun SetWindowLongPtrW(hwnd: Pointer, index: Int, procedure: Pointer): Pointer?
        /** 将消息及其指针宽度参数转发给原窗口过程，返回处理结果。 */
        fun CallWindowProcW(
            previous: Pointer,
            hwnd: Pointer,
            message: Int,
            wParam: Pointer?,
            lParam: Pointer?,
        ): Pointer?
    }

    /** 输入法上下文管理和组字、候选窗口定位使用的 Imm32 接口。 */
    @Suppress("ktlint:standard:function-naming")
    interface Imm32 : StdCallLibrary {
        /** 按标志为窗口关联默认输入法上下文或解除关联，返回操作是否成功。 */
        fun ImmAssociateContextEx(hwnd: Pointer, context: Pointer?, flags: Int): Boolean
        /** 取得窗口的输入法上下文，成功后须配对调用 [ImmReleaseContext]。 */
        fun ImmGetContext(hwnd: Pointer): Pointer?
        /** 归还从指定窗口取得的上下文，返回操作是否成功。 */
        fun ImmReleaseContext(hwnd: Pointer, context: Pointer): Boolean
        /** 请求按给定样式定位组字窗口，返回系统是否接受。 */
        fun ImmSetCompositionWindow(context: Pointer, form: CompositionForm): Boolean
        /** 请求定位指定索引的候选窗口，返回系统是否接受。 */
        fun ImmSetCandidateWindow(context: Pointer, form: CandidateForm): Boolean
    }

    /** Win32 窗口过程的 JNA 回调，安装期间必须保持强引用。 */
    fun interface WindowProc : StdCallLibrary.StdCallCallback {
        /** 接收窗口消息并返回与原生 LRESULT 等宽的处理结果。 */
        fun invoke(hwnd: Pointer, message: Int, wParam: Pointer?, lParam: Pointer?): Pointer?
    }

    /** 与 Win32 POINT 对齐的客户区坐标。 */
    @Structure.FieldOrder("x", "y")
    class Point : Structure() {
        /** 距客户区左边缘的横坐标。 */
        @JvmField
        var x = 0

        /** 距客户区上边缘的纵坐标。 */
        @JvmField
        var y = 0
    }

    /** 用于输入法定位区域的 Win32 RECT。 */
    @Structure.FieldOrder("left", "top", "right", "bottom")
    class Rect : Structure() {
        /** 左边界横坐标。 */
        @JvmField
        var left = 0

        /** 上边界纵坐标。 */
        @JvmField
        var top = 0

        /** 右边界横坐标。 */
        @JvmField
        var right = 0

        /** 下边界纵坐标。 */
        @JvmField
        var bottom = 0
    }

    /** 传给 ImmSetCompositionWindow 的 COMPOSITIONFORM 结构。 */
    @Structure.FieldOrder("style", "point", "area")
    class CompositionForm : Structure() {
        /** 默认使用 CFS_POINT 指定组字位置。 */
        @JvmField
        var style = 2

        // CFS_POINT
        /** 组字窗口在客户区内的参考位置。 */
        @JvmField
        var point = Point()

        /** 按区域定位时使用的矩形，默认点定位忽略此字段。 */
        @JvmField
        var area = Rect()
    }

    /** 传给 ImmSetCandidateWindow 的 CANDIDATEFORM 结构。 */
    @Structure.FieldOrder("index", "style", "point", "area")
    class CandidateForm : Structure() {
        /** 候选列表索引，默认指向第一组候选。 */
        @JvmField
        var index = 0

        /** 默认使用 CFS_CANDIDATEPOS 指定候选窗位置。 */
        @JvmField
        var style = 0x40

        // CFS_CANDIDATEPOS
        /** 候选窗在客户区内的参考位置。 */
        @JvmField
        var point = Point()

        /** 排除区域模式使用的矩形，默认定位模式忽略此字段。 */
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

    /** 在 Windows 主窗口安装组字消息回调，初始禁用输入法。销毁窗口前须调用 [detach]。 */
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

    /** 根据编辑焦点切换默认输入法上下文。未附着窗口时忽略，禁用时退出组字状态。 */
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

    /** 缓存以客户区左上角为原点的非负坐标，在下次组字消息到达时应用到组字窗和候选窗。 */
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

    /** 恢复窗口原有的消息处理过程，再释放回调引用并退出组字状态。 */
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
