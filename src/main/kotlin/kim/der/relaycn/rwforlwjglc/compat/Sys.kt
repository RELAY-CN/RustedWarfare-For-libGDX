package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW
import org.lwjgl.system.Pointer
import javax.swing.JOptionPane

object Sys {
    @JvmStatic
    fun getTime(): Long = System.nanoTime() / 1_000_000L

    @JvmStatic
    fun getTimerResolution(): Long = 1000L

    @JvmStatic
    fun getVersion(): String = "3.4.3 (Rusted Warfare compatibility)"

    @JvmStatic
    fun is64Bit(): Boolean = Pointer.BITS64

    @JvmStatic
    fun getClipboard(): String? = GLFW.glfwGetClipboardString(Display.window())

    @JvmStatic
    fun alert(title: String, message: String) =
        JOptionPane.showMessageDialog(null, message, title, JOptionPane.ERROR_MESSAGE)

    @JvmStatic
    fun log(message: CharSequence) = System.err.println(message)
}
