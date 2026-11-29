package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW.GLFW_HAT_DOWN
import org.lwjgl.glfw.GLFW.GLFW_HAT_LEFT
import org.lwjgl.glfw.GLFW.GLFW_HAT_RIGHT
import org.lwjgl.glfw.GLFW.GLFW_HAT_UP
import org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_1
import org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_LAST
import org.lwjgl.glfw.GLFW.GLFW_PRESS
import org.lwjgl.glfw.GLFW.glfwGetJoystickAxes
import org.lwjgl.glfw.GLFW.glfwGetJoystickButtons
import org.lwjgl.glfw.GLFW.glfwGetJoystickHats
import org.lwjgl.glfw.GLFW.glfwGetJoystickName
import org.lwjgl.glfw.GLFW.glfwJoystickPresent

class Controller(private val id: Int) {
    fun getName(): String? = glfwGetJoystickName(id)
    fun getAxisCount(): Int = glfwGetJoystickAxes(id)?.remaining() ?: 0
    fun getButtonCount(): Int = glfwGetJoystickButtons(id)?.remaining() ?: 0
    fun getAxisName(axis: Int): String = "Axis $axis"
    fun getAxisValue(axis: Int): Float {
        val axes = glfwGetJoystickAxes(id) ?: return 0f
        return if (axis in 0 until axes.remaining()) axes[axis] else 0f
    }
    fun isButtonPressed(button: Int): Boolean {
        val buttons = glfwGetJoystickButtons(id) ?: return false
        return button in 0 until buttons.remaining() && buttons[button].toInt() == GLFW_PRESS
    }
    fun getXAxisValue(): Float = getAxisValue(0)
    fun getYAxisValue(): Float = getAxisValue(1)
    private fun hat(): Int = glfwGetJoystickHats(id)?.takeIf { it.hasRemaining() }?.get(0)?.toInt() ?: 0
    fun getPovX(): Float = when {
        hat() and GLFW_HAT_LEFT != 0 -> -1f
        hat() and GLFW_HAT_RIGHT != 0 -> 1f
        else -> 0f
    }
    fun getPovY(): Float = when {
        hat() and GLFW_HAT_UP != 0 -> -1f
        hat() and GLFW_HAT_DOWN != 0 -> 1f
        else -> 0f
    }
}

object Controllers {
    private val controllers = ArrayList<Controller>()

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

    @JvmStatic
    fun getControllerCount(): Int = controllers.size

    @JvmStatic
    fun getController(index: Int): Controller = controllers[index]
}
