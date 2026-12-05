package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin

object StandardGameUiTheme : GameUiTheme {
    override fun background(skin: Skin) = skin.newDrawable("pixel", Color.valueOf("101923"))
    override fun heading(title: String, home: Boolean, skin: Skin) = Label(title, skin)
}
