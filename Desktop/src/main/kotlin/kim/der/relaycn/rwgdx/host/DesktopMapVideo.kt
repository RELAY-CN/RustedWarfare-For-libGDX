package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.utils.ScreenUtils
import com.corrodinggames.rts.game.b.b as GameMap
import com.corrodinggames.rts.game.b.c as MapBuffers
import com.corrodinggames.rts.game.i as Game
import kim.der.relaycn.rwgdx.graphics.DesktopGameRenderer
import java.nio.file.Path

/** 在 GL 线程采样暂停的本地对局。调用 finish 交付文件，提前关闭则丢弃未完成的编码。 */
class DesktopMapVideo internal constructor(
    private val game: Game,
    private val renderer: DesktopGameRenderer,
    private val buffers: MapBuffers,
    private val overlay: () -> Unit,
    private val unitSprites: Boolean,
    fps: Double,
    bitrateKbps: Int
) : AutoCloseable {
    private val width = Gdx.graphics.backBufferWidth
    private val height = Gdx.graphics.backBufferHeight
    private val encoder = MapVideoEncoder(width, height, fps, bitrateKbps)
    /** 已送给编码器的帧数。 */
    var frames = 0
        private set

    /** 仅绘制世界层，保留插件提示区，屏蔽玩家侧栏与小地图。 */
    fun writeFrame() {
        check(game.bG && !game.bH && !game.bX.B && game.aq) { "仅可录制暂停的本地对局" }
        check(width == Gdx.graphics.backBufferWidth && height == Gdx.graphics.backBufferHeight)
        val map = game.bL
        val zoom = game.cX
        val x = game.cy
        val y = game.cz
        val full = game.cS
        val fog = map.E
        val icons = game.bQ.showUnitIcons
        val playerBuffers = GameMap.al
        try {
            // 只在世界绘制期间切换视野，隔离玩家地形缓存，防止观战画面进入下一次玩家观测。
            if (unitSprites) game.bQ.showUnitIcons = false
            map.E = false
            GameMap.al = buffers
            game.cS = true
            val margin = game.cm * 0.12f
            game.cX = minOf(game.cl / map.i(), (game.cm - margin) / map.j())
            game.k()
            game.a((map.i() - game.cA) / 2, (map.j() - game.cB - margin / game.cX) / 2)
            if (frames == 0) {
                buffers.d()
                buffers.a()
            }
            renderer.beginFrame()
            try {
                Gdx.gl.glClearColor(0f, 0f, 0f, 1f)
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
                // 原版地形分帧加载，在首个采样点预热缓存。
                if (frames == 0) repeat(16) { map.d(0f) }
                game.c(null, 0f)
            } finally {
                renderer.endFrame()
            }
        } finally {
            GameMap.al = playerBuffers
            game.bQ.showUnitIcons = icons
            map.E = fog
            game.cS = full
            game.cX = zoom
            game.k()
            game.a(x, y)
        }
        overlay()
        encoder.write(ScreenUtils.getFrameBufferPixels(0, 0, width, height, true))
        frames++
    }

    /** 等待 MP4 索引写入完成，返回由调用者接管的本机临时文件。 */
    fun finish(): Path {
        check(frames > 0)
        return encoder.finish()
    }

    override fun close() = encoder.close()
}
