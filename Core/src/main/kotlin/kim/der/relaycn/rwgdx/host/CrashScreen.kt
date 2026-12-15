package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Application.ApplicationType
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.*
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.ScreenViewport
import kim.der.relaycn.rwgdx.plugin.HostResources

/** 错误详情只保留在当前窗口，用户点按后才复制完整堆栈。 */
internal class CrashScreen(failure: Throwable) : AutoCloseable {
    private val report = failure.stackTraceToString()
    private val theme = HostSkin()
    private val viewport = ScreenViewport()
    private val stage = Stage(viewport)

    init {
        val frame = Table().apply { setFillParent(true); pad(12f) }
        val panel = Table().apply { background = theme.fill("B51D19") }
        val gold = Color.valueOf("FFE392")
        panel.add(Label("喜 报", theme).apply { color = gold; setFontScale(2.4f) }).padBottom(4f).row()
        panel.add(Image(theme.newDrawable("pixel", gold))).height(2f).growX().row()
        panel.add(Label("错误", theme).apply { setFontScale(1.2f) }).pad(8f).row()
        // 极长堆栈不参与整页排版，避免耗尽字形缓存或超过批次上限。
        val details = Label(report.take(8192), theme).apply { setWrap(true); color = Color.valueOf("501813") }
        val scroll = ScrollPane(details, theme).apply {
            setScrollingDisabled(true, false)
            setFadeScrollBars(false)
        }
        panel.add(Table().apply {
            background = theme.fill("FFF4DA")
            add(scroll).grow()
        }).grow().minHeight(0f).row()
        val actions = Table()
        actions.defaults().uniformX().growX().minHeight(48f).space(12f)
        actions.add(button("退出") { Gdx.app.exit() })
        actions.add(button("点击复制") {
            try {
                Gdx.app.clipboard.contents = report
                setText("已复制")
            } catch (error: RuntimeException) {
                Gdx.app.error("GameHost", "剪贴板不可用", error)
                setText("复制失败")
            }
        })
        panel.add(actions).growX().padTop(12f)
        frame.add(panel).grow().maxWidth(920f).maxHeight(740f)
        stage.addActor(frame)
        stage.scrollFocus = scroll
        resize(Gdx.graphics.width, Gdx.graphics.height)
        Gdx.input.inputProcessor = stage
    }

    private fun button(title: String, action: TextButton.() -> Unit) =
        TextButton(title, TextButton.TextButtonStyle().apply {
            font = theme.getFont("default-font")
            fontColor = Color.valueOf("65140E")
            up = theme.fill("FFE392"); over = theme.fill("FFF4DA"); down = theme.fill("ECB956")
        }).apply {
            name = title
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent, actor: Actor) = action()
            })
        }

    fun resize(width: Int, height: Int) {
        val density = if (Gdx.app.type == ApplicationType.Android) Gdx.graphics.density else 1f
        viewport.unitsPerPixel = maxOf(1f / density, 340f / width, 300f / height)
        viewport.update(width, height, true)
    }

    fun draw() {
        // 出错时插件可能尚未解除离屏绘制和裁剪。
        FrameBuffer.unbind()
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        viewport.apply()
        ScreenUtils.clear(0.32f, 0.035f, 0.04f, 1f)
        stage.act(Gdx.graphics.deltaTime.coerceAtMost(0.1f))
        stage.draw()
    }

    override fun close() {
        if (Gdx.input.inputProcessor === stage) Gdx.input.inputProcessor = null
        HostResources.close({ stage.dispose() }, { theme.dispose() })
    }
}
