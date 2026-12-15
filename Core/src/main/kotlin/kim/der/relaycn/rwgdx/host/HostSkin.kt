package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.scenes.scene2d.ui.*
import kim.der.relaycn.rwgdx.graphics.GameFonts
import kim.der.relaycn.rwgdx.plugin.HostResources

/** 宿主页面独立于 UI 插件，增量字体的生成器需要与皮肤一起保留。 */
class HostSkin : Skin() {
    private val generator = FreeTypeFontGenerator(GameFonts.resolve())

    init {
        val font = generator.generateFont(FreeTypeFontGenerator.FreeTypeFontParameter().apply {
            size = 20; incremental = true; characters = FreeTypeFontGenerator.DEFAULT_CHARS
        })
        add("default-font", font)
        val pixels = Pixmap(1, 1, Pixmap.Format.RGBA8888)
        try {
            pixels.setColor(Color.WHITE)
            pixels.fill()
            add("pixel", Texture(pixels))
        } finally { pixels.dispose() }
        add("default", Label.LabelStyle(font, Color.WHITE))
        add("default", TextButton.TextButtonStyle().apply {
            this.font = font; fontColor = Color.WHITE; disabledFontColor = Color.valueOf("ABB4BF")
            up = fill("264357"); over = fill("356080"); down = fill("166546")
            checked = fill("166546"); focused = fill("356080"); disabled = fill("26313C")
        })
        add("default", TextField.TextFieldStyle().apply {
            this.font = font; fontColor = Color.WHITE
            background = fill("162D3B"); focusedBackground = fill("264357")
            cursor = newDrawable("pixel", Color.WHITE).apply { minWidth = 2f }
            selection = newDrawable("pixel", Color.valueOf("356080"))
        })
        add("default", ScrollPane.ScrollPaneStyle().apply {
            vScroll = newDrawable("pixel", Color.valueOf("162D3B")).apply { minWidth = 8f }
            vScrollKnob = newDrawable("pixel", Color.valueOf("7894A4")).apply { minWidth = 8f; minHeight = 24f }
        })
    }

    /** 按十六进制颜色为单像素背景着色，设置左右各 14、上下各 10 的内容边距。 */
    fun fill(hex: String) = newDrawable("pixel", Color.valueOf(hex)).apply {
        leftWidth = 14f; rightWidth = 14f; topHeight = 10f; bottomHeight = 10f
    }

    /** 释放皮肤管理的资源和用于按需生成字形的字体生成器。 */
    override fun dispose() = HostResources.close({ super.dispose() }, { generator.dispose() })
}
