package kim.der.relaycn.rwgdx.material

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.utils.Align
import kim.der.relaycn.rwframework.ui.GameEvent
import kim.der.relaycn.rwframework.ui.GameUi
import kim.der.relaycn.rwgdx.graphics.GameFonts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.function.Supplier

/** AI 桌面宿主在绘制线程提供当帧通知。输入、菜单和焦点沿用默认界面。 */
internal class AgentUi(private val menus: GameUi) : GameUi by menus {
    private val clock = SimpleDateFormat("HH:mm:ss 'UTC'XXX", Locale.ROOT)
    private val glyphs = GlyphLayout()
    private val batch = SpriteBatch()
    private val generator = FreeTypeFontGenerator(GameFonts.resolve())
    private val font: BitmapFont = generator.generateFont(FreeTypeFontGenerator.FreeTypeFontParameter().apply {
        incremental = true
        size = 16
    })
    private val pixel = Pixmap(1, 1, Pixmap.Format.RGBA8888).let {
        try {
            it.setColor(Color.WHITE)
            it.fill()
            Texture(it)
        } finally { it.dispose() }
    }
    private val panel = Color.valueOf("101C2BFA")
    private val accent = Color.valueOf("69EAD1")
    private val muted = Color.valueOf("CBD9E7")

    override fun render(deltaSeconds: Float) {
        val source = Gdx.app.applicationListener as? Supplier<*>
        val notice = source?.get() as? GameEvent.Notice
        if (notice == null) {
            menus.render(deltaSeconds)
            return
        }
        // 波次提示位于战场中央，右侧 250 像素由资源和小地图占用。
        val width = Gdx.graphics.width.toFloat()
        val height = Gdx.graphics.height.toFloat()
        val left = 64f
        val right = width - maxOf(250f, width * 0.20f)
        val center = right / 2f
        val end = center - 105f
        if (end - left < 165f) return
        val time = clock.format(Date())
        val zone = clock.timeZone.id
        batch.projectionMatrix.setToOrtho2D(0f, 0f, width, height)
        batch.begin()
        try {
            batch.color = panel
            batch.draw(pixel, left, height - 52f, end - left, 52f)
            batch.color = accent
            batch.draw(pixel, left, height - 52f, 3f, 52f)
            batch.color = Color.WHITE
            font.color = accent
            font.draw(batch, notice.title, left + 12f, height - 7f)
            glyphs.setText(font, notice.message, 0, notice.message.length, Color.WHITE,
                end - left - 22f, Align.left, false, "…")
            font.draw(batch, glyphs, left + 12f, height - 29f)
            glyphs.setText(font, time)
            val timeWidth = glyphs.width
            glyphs.setText(font, zone)
            val clockWidth = maxOf(timeWidth, glyphs.width) + 24f
            if (right - clockWidth > width / 2f + 105f) {
                batch.color = panel
                batch.draw(pixel, right - clockWidth, height - 52f, clockWidth, 52f)
                batch.color = Color.WHITE
                font.color = Color.WHITE
                font.draw(batch, time, right - clockWidth + 12f, height - 7f)
                font.color = muted
                font.draw(batch, zone, right - clockWidth + 12f, height - 29f)
            }
        } finally { batch.end() }
    }

    override fun close() {
        pixel.dispose()
        font.dispose()
        generator.dispose()
        batch.dispose()
        menus.close()
    }
}
