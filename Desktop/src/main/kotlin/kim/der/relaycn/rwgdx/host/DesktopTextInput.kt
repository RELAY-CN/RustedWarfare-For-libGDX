package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Input
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.viewport.ScreenViewport
import kim.der.relaycn.rwframework.ui.GamePhase
import kim.der.relaycn.rwgdx.plugin.HostResources

/** LWJGL3 的 getTextInput 直接回调取消。使用独立舞台，在输入期间隔离游戏快捷键和鼠标。 */
internal class DesktopTextInput(
    title: String, initial: String, val phase: GamePhase,
    private val finish: (DesktopTextInput, String?) -> Unit
) : Stage(ScreenViewport()) {
    private val theme = HostSkin()
    private val field = TextField(initial, theme).apply {
        setPasswordCharacter('*')
        isPasswordMode = PasswordInput.isPassword(title)
        setFocusTraversal(false)
        selectAll()
    }

    init {
        val dialog = Table().apply {
            background = theme.fill("122332")
            pad(22f)
            defaults().growX().space(12f)
            add(Label(title, theme).apply { setWrap(true) }).colspan(2).row()
            add(field).colspan(2).minWidth(0f).height(52f).row()
            add(button("取消", ::cancel)).uniformX().height(48f)
            add(button("确定") { finish(this@DesktopTextInput, field.text) }).uniformX().height(48f)
        }
        addActor(Table().apply {
            setFillParent(true)
            background = theme.fill("050B16BD")
            pad(12f)
            add(dialog).growX().maxWidth(480f)
        })
        keyboardFocus = field
    }

    private fun button(title: String, action: () -> Unit) = TextButton(title, theme).apply {
        addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent, actor: Actor) = action()
        })
    }

    override fun keyDown(keyCode: Int): Boolean {
        when (keyCode) {
            Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER -> finish(this, field.text)
            Input.Keys.ESCAPE -> cancel()
            else -> return super.keyDown(keyCode)
        }
        return true
    }

    fun cancel() = finish(this, null)

    override fun dispose() = HostResources.close({ super.dispose() }, { theme.dispose() })
}
