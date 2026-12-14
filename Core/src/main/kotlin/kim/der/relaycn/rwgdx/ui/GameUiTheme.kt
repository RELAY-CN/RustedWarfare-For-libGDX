package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.utils.Drawable

/** 主题只控制外观与布局；菜单业务继续由 GameClient 和 GameSnapshot 驱动。 */
interface GameUiTheme {
    /** 生成增量字体时使用的基础像素字号。 */
    val fontSize: Int get() = 18
    /** 是否请求宿主在菜单背后绘制游戏画面。 */
    val showsGameBackground: Boolean get() = false
    /** 在默认样式创建后定制皮肤，添加的资源随皮肤一起释放。 */
    fun configure(skin: Skin) {}
    /** 返回用于整张菜单根表的背景。 */
    fun background(skin: Skin): Drawable
    /** 为当前页创建标题控件，home 表示主页。 */
    fun heading(title: String, home: Boolean, skin: Skin): Actor
    /** 返回标题和页面主体允许的最大逻辑宽度。 */
    fun contentWidth(home: Boolean): Float = 760f
    /** 返回标题行在舞台中占用的逻辑高度。 */
    fun headingHeight(home: Boolean): Float = 40f
}
