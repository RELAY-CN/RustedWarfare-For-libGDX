package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW
import org.lwjgl.system.Pointer
import javax.swing.JOptionPane

/** 向旧版调用提供计时、平台信息和桌面提示。 */
object Sys {
    /** 以毫秒返回单调时钟读数，起点与日历时间无关。 */
    @JvmStatic
    fun getTime(): Long = System.nanoTime() / 1_000_000L

    /** 每秒包含的 [getTime] 计时单位数。 */
    @JvmStatic
    fun getTimerResolution(): Long = 1000L

    /** 返回兼容层声明的 LWJGL 版本说明。 */
    @JvmStatic
    fun getVersion(): String = "3.4.3 (Rusted Warfare compatibility)"

    /** 按当前进程的原生指针宽度判断是否为 64 位。 */
    @JvmStatic
    fun is64Bit(): Boolean = Pointer.BITS64

    /** 通过主窗口读取剪贴板文本，无法取得文本时返回 null。 */
    @JvmStatic
    fun getClipboard(): String? = GLFW.glfwGetClipboardString(Display.window())

    /** 用 Swing 模态错误框显示标题和消息。 */
    @JvmStatic
    fun alert(title: String, message: String) =
        JOptionPane.showMessageDialog(null, message, title, JOptionPane.ERROR_MESSAGE)

    /** 将兼容层消息写入标准错误流。 */
    @JvmStatic
    fun log(message: CharSequence) = System.err.println(message)
}
