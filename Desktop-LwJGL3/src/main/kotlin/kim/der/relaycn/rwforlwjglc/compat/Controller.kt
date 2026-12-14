package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW.GLFW_HAT_DOWN
import org.lwjgl.glfw.GLFW.GLFW_HAT_LEFT
import org.lwjgl.glfw.GLFW.GLFW_HAT_RIGHT
import org.lwjgl.glfw.GLFW.GLFW_HAT_UP
import org.lwjgl.glfw.GLFW.GLFW_PRESS
import org.lwjgl.glfw.GLFW.glfwGetJoystickAxes
import org.lwjgl.glfw.GLFW.glfwGetJoystickButtons
import org.lwjgl.glfw.GLFW.glfwGetJoystickHats
import org.lwjgl.glfw.GLFW.glfwGetJoystickName
import org.lwjgl.glfw.GLFW.glfwJoystickPresent

/** 按 GLFW 设备编号读取手柄的即时状态。 */
class Controller(private val id: Int) {
    /** 返回驱动提供的名称，无法读取时为 null。 */
    fun getName(): String? = glfwGetJoystickName(id)
    /** 当前可读的轴数，设备不可用时为零。 */
    fun getAxisCount(): Int = glfwGetJoystickAxes(id)?.remaining() ?: 0
    /** 当前可读的按钮数，设备不可用时为零。 */
    fun getButtonCount(): Int = glfwGetJoystickButtons(id)?.remaining() ?: 0
    /** 按零基序号生成兼容名称，不访问设备。 */
    fun getAxisName(axis: Int): String = "Axis $axis"
    /** 读取指定轴的原始值，设备不可用或索引越界时返回零。 */
    fun getAxisValue(axis: Int): Float {
        val axes = glfwGetJoystickAxes(id) ?: return 0f
        return if (axis in 0 until axes.remaining()) axes[axis] else 0f
    }
    /** 仅当按钮存在且当前处于按下状态时返回 true。 */
    fun isButtonPressed(button: Int): Boolean {
        val buttons = glfwGetJoystickButtons(id) ?: return false
        return button in 0 until buttons.remaining() && buttons[button].toInt() == GLFW_PRESS
    }
    /** 按旧接口约定将第一个轴作为横轴。 */
    fun getXAxisValue(): Float = getAxisValue(0)
    /** 按旧接口约定将第二个轴作为纵轴。 */
    fun getYAxisValue(): Float = getAxisValue(1)
    private fun hat(): Int = glfwGetJoystickHats(id)?.takeIf { it.hasRemaining() }?.get(0)?.toInt() ?: 0
    /** 首个方向帽的水平分量，左为 -1，右为 1，其余为零。 */
    fun getPovX(): Float = when {
        hat() and GLFW_HAT_LEFT != 0 -> -1f
        hat() and GLFW_HAT_RIGHT != 0 -> 1f
        else -> 0f
    }
    /** 首个方向帽的垂直分量，上为 -1，下为 1，其余为零。 */
    fun getPovY(): Float = when {
        hat() and GLFW_HAT_UP != 0 -> -1f
        hat() and GLFW_HAT_DOWN != 0 -> 1f
        else -> 0f
    }
}
