package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_1
import org.lwjgl.glfw.GLFW.GLFW_JOYSTICK_LAST
import org.lwjgl.glfw.GLFW.glfwGetJoystickAxes
import org.lwjgl.glfw.GLFW.glfwGetJoystickButtons
import org.lwjgl.glfw.GLFW.glfwGetJoystickHats
import org.lwjgl.glfw.GLFW.glfwGetJoystickName
import org.lwjgl.glfw.GLFW.glfwJoystickPresent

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
