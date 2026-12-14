package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_1
import org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_LAST
import org.lwjgl.glfw.GLFW.glfwGetJoystickAxes
import org.lwjgl.glfw.GLFW.glfwGetJoystickButtons
import org.lwjgl.glfw.GLFW.glfwGetJoystickHats
import org.lwjgl.glfw.GLFW.glfwGetJoystickName
import org.lwjgl.glfw.GLFW.glfwJoystickPresent

/** 保存最近一次扫描发现的手柄，按 GLFW 设备编号排序。 */
object Controllers {
    private val controllers = ArrayList<Controller>()

    /** 初始化 GLFW 并重建列表，热插拔后需重新扫描。 */
    @JvmStatic
    fun create() {
        Display.initialize()
        controllers.clear()
        for (id in GLFW_JOYSTICK_1..GLFW_JOYSTICK_LAST) {
            if (glfwJoystickPresent(id)) {
                controllers.add(Controller(id))
            }
        }
    }

    /** 返回上次扫描的手柄数量，首次扫描前为零。 */
    @JvmStatic
    fun getControllerCount(): Int = controllers.size

    /**
     * 按扫描列表的零基下标取得手柄。
     *
     * @throws IndexOutOfBoundsException 下标超出本次扫描范围
     */
    @JvmStatic
    fun getController(index: Int): Controller = controllers[index]
}
