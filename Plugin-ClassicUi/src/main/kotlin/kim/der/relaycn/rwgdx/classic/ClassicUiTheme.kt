package kim.der.relaycn.rwgdx.classic

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.NinePatch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.utils.NinePatchDrawable
import com.badlogic.gdx.utils.Scaling
import kim.der.relaycn.rwgdx.plugin.UiAssets
import kim.der.relaycn.rwgdx.ui.GameUiTheme

class ClassicUiTheme(private val assets: UiAssets) : GameUiTheme {
    override val fontSize = 22
    override val showsGameBackground = true
    override fun contentWidth(home: Boolean) = if (home) 380f else 680f
    override fun headingHeight(home: Boolean) = if (home) 120f else 42f
    override fun configure(skin: Skin) {
        fun texture(name: String): Texture {
            val bytes = assets.image(name)
            val pixels = Pixmap(bytes, 0, bytes.size)
            return try { Texture(pixels).also { skin.add("classic-$name", it) } } finally { pixels.dispose() }
        }
        texture("title")
        val normal = texture("rounded_white_button")
        val border = (normal.height / 2 - 1).coerceIn(1, normal.width / 2)
        // 圆角切片与文字内边距独立，避免素材的半高圆角把移动端按钮撑到屏幕外。
        val patch = NinePatch(normal, border, border, border, border).apply { setPadding(14f, 14f, 6f, 6f) }
        val button = NinePatchDrawable(patch)
        skin.get(TextButton.TextButtonStyle::class.java).apply {
            up = button.tint(Color.valueOf("C9CDC8"))
            over = button.tint(Color.valueOf("F2F4DA"))
            down = button.tint(Color.valueOf("A2BD85"))
            checked = down
            disabled = button.tint(Color.valueOf("737B72"))
            fontColor = Color.valueOf("F4F5F0")
            disabledFontColor = Color.valueOf("A3ACA1")
        }
    }
    override fun background(skin: Skin) = skin.newDrawable("pixel", Color(0.04f, 0.07f, 0.03f, 0.28f))
    override fun heading(title: String, home: Boolean, skin: Skin): Actor =
        if (home) Image(skin.get("classic-title", Texture::class.java)).apply { setScaling(Scaling.fit) }
        else Label(title, skin).apply { setAlignment(com.badlogic.gdx.utils.Align.center) }
}
