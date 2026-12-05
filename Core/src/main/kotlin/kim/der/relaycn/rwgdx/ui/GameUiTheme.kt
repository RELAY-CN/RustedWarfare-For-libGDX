package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.utils.Drawable

/** 主题只控制外观与布局；菜单业务继续由 GameClient 和 GameSnapshot 驱动。 */
interface GameUiTheme {
    val fontSize: Int get() = 18
    val showsGameBackground: Boolean get() = false
    fun configure(skin: Skin) {}
    fun background(skin: Skin): Drawable
    fun heading(title: String, home: Boolean, skin: Skin): Actor
    fun contentWidth(home: Boolean): Float = 760f
    fun headingHeight(home: Boolean): Float = 40f
}
