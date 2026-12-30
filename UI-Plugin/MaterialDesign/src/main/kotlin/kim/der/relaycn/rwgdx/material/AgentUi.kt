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
        val right = width - minOf(width * .32f, maxOf(250f, width * .20f))
        val time = clock.format(Date())
        val zone = clock.timeZone.id
        glyphs.setText(font, time)
        val timeWidth = glyphs.width
        glyphs.setText(font, zone)
        val clockWidth = maxOf(timeWidth, glyphs.width) + 24f
        // 先为时钟留位，空间不足时上下排列，避免整块时间或操作栏消失。
        val stacked = right - left - clockWidth < 280f
        val end = if (stacked) right else minOf(right - clockWidth - 8f, maxOf(left + 320f, right / 2f - 105f))
        val clockLeft = if (stacked) left else right - clockWidth
        val title = notice.title.substringBefore('\n')
        val economy = notice.title.substringAfter('\n', "")
        val infoHeight = if (economy.isEmpty()) 52f else 74f
        val clockTop = if (stacked) height - infoHeight else height
        batch.projectionMatrix.setToOrtho2D(0f, 0f, width, height)
        batch.begin()
        try {
            batch.color = panel
            batch.draw(pixel, left, height - infoHeight, end - left, infoHeight)
            batch.draw(pixel, clockLeft, clockTop - 52f, clockWidth, 52f)
            batch.color = accent
            batch.draw(pixel, left, height - infoHeight, 3f, infoHeight)
            batch.color = Color.WHITE
            val textWidth = (end - left - 22f).coerceAtLeast(1f)
            glyphs.setText(font, title, 0, title.length, accent, textWidth, Align.left, false, "…")
            font.draw(batch, glyphs, left + 12f, height - 7f)
            if (economy.isNotEmpty()) {
                glyphs.setText(font, economy, 0, economy.length, muted, textWidth, Align.left, false, "…")
                font.draw(batch, glyphs, left + 12f, height - 51f)
            }
            glyphs.setText(font, notice.message, 0, notice.message.length, Color.WHITE,
                textWidth, Align.left, false, "…")
            font.draw(batch, glyphs, left + 12f, height - 29f)
            font.color = Color.WHITE
            font.draw(batch, time, clockLeft + 12f, clockTop - 7f)
            font.color = muted
            font.draw(batch, zone, clockLeft + 12f, clockTop - 29f)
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
