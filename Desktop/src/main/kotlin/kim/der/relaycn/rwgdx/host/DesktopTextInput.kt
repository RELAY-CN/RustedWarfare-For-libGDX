package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Input
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.TextButton
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.viewport.ScreenViewport
import kim.der.relaycn.rwframework.ui.GamePhase
import kim.der.relaycn.rwgdx.plugin.HostResources

/** LWJGL3 的 getTextInput 直接回调取消。独立舞台为输入、确认和提示隔离游戏快捷键及鼠标。 */
internal class DesktopTextInput(
    title: String, initial: String?, val phase: GamePhase, canCancel: Boolean, canReturn: Boolean,
    private val finish: (DesktopTextInput, InGameMenu.Decision?) -> Unit
) : Stage(ScreenViewport()) {
    private val theme = HostSkin()
    private val field = initial?.let { TextField(it, theme) }?.apply {
        setPasswordCharacter('*')
        isPasswordMode = PasswordInput.isPassword(title)
        setFocusTraversal(false)
        selectAll()
    }
    val text get() = field?.text

    init {
        val label = Label(title, theme).apply { setWrap(true) }
        val scroll = ScrollPane(label, ScrollPane.ScrollPaneStyle()).apply { setScrollingDisabled(true, false) }
        val dialog = Table().apply {
            background = theme.fill("122332")
            pad(22f)
            defaults().growX().space(12f)
            if (canCancel) add(label).colspan(2).row()
            else add(scroll).height(240f).row()
            if (field != null) add(field).colspan(2).minWidth(0f).height(52f).row()
            if (canReturn) add(button("返回房间") {
                finish(this@DesktopTextInput, InGameMenu.Decision.RETURN_TO_ROOM)
            }).colspan(2).height(48f).row()
            if (canCancel) add(button("取消", ::cancel)).uniformX().height(48f)
            add(button("确定", ::accept)).uniformX().height(48f)
        }
        addActor(Table().apply {
            setFillParent(true)
            background = theme.fill("050B16BD")
            pad(12f)
            add(dialog).growX().maxWidth(480f)
        })
        keyboardFocus = field
        if (!canCancel) scrollFocus = scroll
    }

    private fun button(title: String, action: () -> Unit) = TextButton(title, theme).apply {
        addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent, actor: Actor) = action()
        })
    }

    override fun keyDown(keyCode: Int): Boolean {
        when (keyCode) {
            Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER -> accept()
            Input.Keys.ESCAPE -> cancel()
            else -> return super.keyDown(keyCode)
        }
        return true
    }

    fun cancel() = finish(this, null)
    private fun accept() = finish(this, InGameMenu.Decision.ACCEPT)

    override fun dispose() = HostResources.close({ super.dispose() }, { theme.dispose() })
}
