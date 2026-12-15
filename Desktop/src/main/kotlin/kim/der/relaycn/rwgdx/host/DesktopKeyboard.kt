package kim.der.relaycn.rwgdx.host

import android.view.KeyEvent
import com.badlogic.gdx.Input.Keys
import com.corrodinggames.rts.gameFramework.l as GameEngine
import com.corrodinggames.rts.gameFramework.utility.SlickToAndroidKeycodes
import com.corrodinggames.rts.java.v as OriginalKeyboard

/** 让对局输入、按键页和原版设置文件共用引擎键码。 */
internal object DesktopKeyboard : OriginalKeyboard() {
    // libGDX 的左右 Ctrl 在引擎中对应媒体键，原版修饰键检测只认 Android 键码。
    fun engineCode(code: Int): Int = when (code) {
        Keys.CONTROL_LEFT -> SlickToAndroidKeycodes.a("CTRL_LEFT")
        Keys.CONTROL_RIGHT -> SlickToAndroidKeycodes.a("CTRL_RIGHT")
        else -> code
    }

    fun bindingCode(name: String): Int {
        val code = SlickToAndroidKeycodes.a(name)
        // 原版配置词表比引擎的按键状态数组更大，超出的键即使能写入也无法触发。
        require(code in 1..KeyEvent.a()) { "引擎不支持按键 $name" }
        return code
    }

    override fun c(code: Int, modifiers: Int): String {
        val original = super.c(code, modifiers)
        if (original.substringAfterLast('+') != "unknown") return original
        // Slick 缺少 PLUS、MOVE_END 等反向映射，按原版读取配置时的规则规范化 Android 键名。
        val name = KeyEvent.b(code).removePrefix("KEYCODE_").replace("NUMPAD_", "NUMPAD").replace("NUM_", "NUMPAD")
        return GameEngine.j(modifiers) + name
    }
}
