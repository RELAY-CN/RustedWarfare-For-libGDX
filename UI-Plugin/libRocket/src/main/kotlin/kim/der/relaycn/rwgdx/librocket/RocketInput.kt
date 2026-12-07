package kim.der.relaycn.rwgdx.librocket

import com.badlogic.gdx.Input

/** Rocket 1.x 的 KeyIdentifier 与 libGDX keycode 不同，不能直接透传。 */
internal object RocketInput {
    fun key(code: Int): Int? = when (code) {
        in Input.Keys.A..Input.Keys.Z -> code - Input.Keys.A + 12
        in Input.Keys.NUM_0..Input.Keys.NUM_9 -> code - Input.Keys.NUM_0 + 2
        Input.Keys.SPACE -> 1
        Input.Keys.BACKSPACE -> 69
        Input.Keys.TAB -> 70
        Input.Keys.ENTER -> 72
        Input.Keys.ESCAPE, Input.Keys.BACK -> 81
        Input.Keys.PAGE_UP -> 82
        Input.Keys.PAGE_DOWN -> 83
        Input.Keys.END -> 84
        Input.Keys.HOME -> 85
        Input.Keys.LEFT -> 86
        Input.Keys.UP -> 87
        Input.Keys.RIGHT -> 88
        Input.Keys.DOWN -> 89
        Input.Keys.INSERT -> 90
        Input.Keys.FORWARD_DEL -> 91
        else -> null
    }

    fun button(code: Int): Int? = when (code) {
        Input.Buttons.LEFT -> 0
        Input.Buttons.RIGHT -> 1
        Input.Buttons.MIDDLE -> 2
        else -> null
    }
}
