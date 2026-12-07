package kim.der.relaycn.rwgdx.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.NinePatch
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.utils.NinePatchDrawable
import com.badlogic.gdx.utils.Align

/** 只集中纹理资源和语义色，导航与页面行为由 renderer 保持一致。 */
abstract class DesignedGameUiTheme(
    private val canvas: String,
    private val surface: String,
    private val accent: String,
    private val onAccent: String,
    private val text: String,
    private val radius: Int,
) : GameUiTheme {
    override fun contentWidth(home: Boolean) = 1100f
    override fun headingHeight(home: Boolean) = if (home) 76f else 56f
    override fun background(skin: Skin) = skin.newDrawable("pixel", Color.valueOf(canvas))
    override fun heading(title: String, home: Boolean, skin: Skin) = Label(title, skin).apply {
        setFontScale(if (home) 1.65f else 1.3f)
        setAlignment(Align.left)
        setWrap(true)
    }

    override fun configure(skin: Skin) {
        val size = radius * 2 + 3
        val pixels = Pixmap(size, size, Pixmap.Format.RGBA8888)
        pixels.setColor(Color.WHITE)
        pixels.fillRectangle(radius, 0, size - radius * 2, size)
        pixels.fillRectangle(0, radius, size, size - radius * 2)
        for (x in intArrayOf(radius, size - radius - 1)) {
            for (y in intArrayOf(radius, size - radius - 1)) pixels.fillCircle(x, y, radius)
        }
        val texture = try { Texture(pixels) } finally { pixels.dispose() }
        skin.add("design-surface", texture)
        val rounded = NinePatchDrawable(NinePatch(texture, radius, radius, radius, radius).apply {
            setPadding(16f, 16f, 10f, 10f)
        })
        skin.get(Label.LabelStyle::class.java).fontColor = Color.valueOf(text)
        skin.get(TextButton.TextButtonStyle::class.java).apply {
            fontColor = Color.valueOf(text)
            up = rounded.tint(Color.valueOf(surface))
            over = rounded.tint(Color.valueOf(surface).lerp(Color.valueOf(accent), 0.22f))
            down = rounded.tint(Color.valueOf(accent))
            checked = down
            checkedFontColor = Color.valueOf(onAccent)
            downFontColor = Color.valueOf(onAccent)
            disabled = rounded.tint(Color.valueOf(surface))
            disabledFontColor = Color.valueOf(text).lerp(Color.valueOf(surface), 0.45f)
        }
    }
}
