package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics
import org.lwjgl.glfw.GLFW
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.InputListener
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.*
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.ScreenViewport
import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import kim.der.relaycn.rwgdx.plugin.HostResources
import java.io.File
import java.util.concurrent.Executors

/** 缺插件时在同一个 GL 窗口完成安装；校验通过才创建游戏引擎。 */
class DesktopStartupApplication : GuardedApplication() {
    private var game: DesktopGameApplication? = null
    private var stage: Stage? = null
    private var skin: Skin? = null
    private val imports = Executors.newSingleThreadExecutor { task ->
        Thread(task, "rw-plugin-import").apply { isDaemon = true }
    }
    private var declarations = emptyList<PluginDeclaration>()
    private lateinit var selectedUi: String
    private var uiPicked = false
    private var selectedProtocol = System.getProperty("rw.protocol", "legacy")
    private var busy = false
    private var launchAfterDraw = false
    private var disposed = false
    private var message = "正在检查插件…"
    private var draftPath = ""
    private val focusOrder = mutableListOf<Actor>()
    private var root: Table? = null
    private var status: Label? = null
    private var start: TextButton? = null
    private var scroller: ScrollPane? = null
    private var loading: ProgressBar? = null
    private var lastDraw = 0L
    private val milestones = listOf("Asset Index", "SettingsEngine", "AudioEngine", "Unit.loadAllUnits",
        "Loading custom unit data", "getAllUnitsChecksum", "Loading map data", "init complete", "正在加载界面插件")

    /** 在当前窗口准备插件选择界面并异步扫描，已有选择通过校验后自动启动游戏。 */
    override fun createGame() {
        selectedUi = DesktopPluginPicker.initialUi()
        installPicker()
        refresh(startWhenValid = true)
    }

    private fun installPicker() {
        skin = HostSkin()
        root = Table().apply { setFillParent(true); pad(24f) }
        val picker = Stage(ScreenViewport())
        stage = picker
        Gdx.input.inputProcessor = protect(picker)
        picker.addActor(root!!)
        picker.addCaptureListener(object : InputListener() {
            override fun keyDown(event: InputEvent, keycode: Int): Boolean {
                if (keycode == Input.Keys.ESCAPE) { Gdx.app.exit(); return true }
                if (keycode == Input.Keys.TAB) {
                    val enabled = focusOrder.filter { (it !is Button || !it.isDisabled) && (it !is TextField || !it.isDisabled) }
                    if (enabled.isEmpty()) return true
                    val direction = if (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) ||
                        Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)) -1 else 1
                    val index = enabled.indexOf(picker.keyboardFocus)
                    val next = if (index < 0) { if (direction < 0) enabled.lastIndex else 0 }
                        else (index + direction + enabled.size) % enabled.size
                    picker.keyboardFocus = enabled[next]
                    scroller?.let { scroll ->
                        scroll.validate()
                        val target = enabled[next]
                        scroll.scrollTo(target.x, target.y, target.width, target.height)
                        scroll.updateVisualScroll()
                    }
                    event.stop()
                    return true
                }
                val button = picker.keyboardFocus as? TextButton
                if (button != null && !button.isDisabled && keycode in listOf(Input.Keys.ENTER, Input.Keys.SPACE)) {
                    button.fire(ChangeListener.ChangeEvent())
                    event.stop()
                    return true
                }
                return false
            }
        })
    }

    private fun rebuild() {
        loading = null
        root!!.clearChildren()
        focusOrder.clear()
        val body = Table().apply { defaults().growX().space(8f); pad(8f); top() }
        fun text(value: String) = Label(value, skin).apply { setWrap(true) }
        body.add(text("游戏插件")).row()
        body.add(text("安装界面插件后开始游戏。可将 JAR 拖入窗口，也可粘贴完整路径导入。")).row()
        body.add(text("插件目录：${DesktopPluginLoader.directory()}")).row()
        body.add(button("复制插件目录") {
            Gdx.app.clipboard.contents = DesktopPluginLoader.directory().absolutePath
            status!!.setText("插件目录已复制。")
        }).row()
        body.add(text("插件 JAR 路径")).padTop(12f).row()
        val path = TextField(draftPath, skin).apply {
            isDisabled = busy
            setFocusTraversal(false)
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent, actor: Actor) { draftPath = this@apply.text }
            })
        }
        focusOrder += path
        body.add(path).minHeight(48f).row()
        body.add(button("导入插件") { importFiles(listOf(File(draftPath.trim().trim('"')))) }).row()
        body.add(text("界面")).padTop(12f).row()
        val interfaces = declarations.flatMap { declaration -> declaration.uiIds.map { it to declaration } }.sortedBy { it.first }
        if (interfaces.isEmpty()) body.add(text("尚未安装界面插件，默认界面为 rmlui。")).row()
        val uiButtons = mutableListOf<TextButton>()
        interfaces.forEach { (id, declaration) ->
            val available = declaration.supportsPlatform()
            val label = if (available) id else "$id（不支持 ${PluginDeclaration.currentPlatform()}）"
            val choice = button(label, available) {
                selectedUi = id
                uiPicked = true
                uiButtons.forEach { it.isChecked = it.name == id }
                updateSelection()
            }.apply { name = id; setProgrammaticChangeEvents(false); isChecked = available && id == selectedUi }
            uiButtons += choice
            body.add(choice).row()
        }
        body.add(text("联机协议")).padTop(12f).row()
        val protocols = listOf("legacy" to true) + declarations.flatMap { declaration ->
            declaration.protocolIds.map { it to declaration.supportsPlatform() }
        }
        val protocolButtons = mutableListOf<TextButton>()
        protocols.forEach { (id, available) ->
            val label = if (id == "legacy") "原版协议" else if (available) id else "$id（当前平台不可用）"
            val choice = button(label, available) {
                selectedProtocol = id
                protocolButtons.forEach { it.isChecked = it.name == id }
                updateSelection()
            }.apply { name = id; setProgrammaticChangeEvents(false); isChecked = available && id == selectedProtocol }
            protocolButtons += choice
            body.add(choice).row()
        }
        status = text(message)
        body.add(status).padTop(12f).row()
        body.add(button("刷新插件") { refresh() }).row()
        start = button("开始游戏") { refresh(startWhenValid = true) }
        body.add(start).row()
        body.add(button("退出", enabled = true, duringWork = true) { Gdx.app.exit() }).row()
        val scroll = ScrollPane(body, skin).apply { setScrollingDisabled(true, false); setFadeScrollBars(false) }
        scroller = scroll
        root!!.add(scroll).grow().maxWidth(880f)
        stage!!.scrollFocus = scroll
        updateSelection(preserveMessage = true)
    }

    private fun showLoading(title: String) {
        val table = root!!
        table.clearChildren()
        focusOrder.clear()
        stage!!.keyboardFocus = null
        stage!!.scrollFocus = null
        scroller = null
        start = null
        val theme = skin!!
        table.add(Label("Rusted Warfare", theme).apply { setFontScale(1.6f) }).left().padBottom(24f).row()
        val style = ProgressBar.ProgressBarStyle().apply {
            background = theme.newDrawable("pixel", Color.valueOf("264357")).apply { minHeight = 6f }
            knobBefore = theme.newDrawable("pixel", Color.valueOf("72CEAA"))
        }
        loading = ProgressBar(0f, milestones.size + 1f, 1f, false, style)
        table.add(loading).growX().maxWidth(520f).row()
        status = Label(title, theme).apply { setEllipsis(true) }
        table.add(status).growX().maxWidth(520f).padTop(12f)
        lastDraw = System.nanoTime()
    }

    private fun drawPicker() {
        val now = System.nanoTime()
        val delta = ((now - lastDraw) / 1e9f).coerceIn(0f, 0.1f)
        lastDraw = now
        ScreenUtils.clear(0.035f, 0.065f, 0.095f, 1f)
        stage?.let { it.act(delta); it.draw() }
    }

    private fun updateLoading(message: String) {
        val bar = loading ?: return
        val step = milestones.indexOf(message)
        if (step >= 0) bar.value = maxOf(bar.value, step + 2f)
        if (step < 0 && System.nanoTime() - lastDraw < 50_000_000L) return
        status?.setText("${bar.value.toInt()} / ${bar.maxValue.toInt()}    $message")
        // 原引擎在 GL 线程同步创建，期间主循环不能换帧。仅在默认帧缓冲上展示已到达的阶段。
        val graphics = Gdx.graphics as Lwjgl3Graphics
        val binding = com.badlogic.gdx.utils.BufferUtils.newIntBuffer(1)
        Gdx.gl.glGetIntegerv(com.badlogic.gdx.graphics.GL20.GL_FRAMEBUFFER_BINDING, binding)
        if (binding[0] != 0) return
        drawPicker()
        GLFW.glfwSwapBuffers(graphics.window.windowHandle)
    }

    private fun button(label: String, enabled: Boolean = true, duringWork: Boolean = false, action: () -> Unit): TextButton =
        TextButton(label, skin).apply {
            isDisabled = !enabled || (busy && !duringWork)
            labelCell.minHeight(28f)
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent, actor: Actor) { if (!isDisabled) action() }
            })
            focusOrder += this
        }

    private fun selectionProblem(): String? = try {
        DesktopPluginPicker.validate(declarations, selectedUi, selectedProtocol)
        null
    } catch (failure: Exception) { failure.message ?: failure.javaClass.simpleName }

    private fun updateSelection(preserveMessage: Boolean = false) {
        val problem = selectionProblem()
        start!!.isDisabled = busy || problem != null
        if (!preserveMessage) status!!.setText(problem ?: "已选择 $selectedUi，可以开始游戏。")
    }

    private fun refresh(startWhenValid: Boolean = false) = work("正在检查插件…", startWhenValid) {
        DesktopPluginPicker.scan()
    }

    /** 空闲时按顺序导入插件，遇到失败后仍刷新已安装列表。游戏启动或宿主关闭后忽略请求。 */
    fun importFiles(files: List<File>) {
        if (game != null || disposed || busy) return
        work("正在导入插件…", install = files)
    }

    private fun work(progress: String, startWhenValid: Boolean = false, install: List<File> = emptyList(),
        action: () -> List<PluginDeclaration> = { DesktopPluginPicker.scan() }) {
        if (busy || disposed) return
        busy = true
        message = progress
        if (startWhenValid) showLoading(progress) else rebuild()
        val application = Gdx.app
        imports.execute {
            val importFailure = try {
                install.forEach { DesktopPluginPicker.install(it, DesktopPluginLoader.directory()) }
                null
            } catch (failure: Exception) { failure }
            val result = try { Result.success(action()) } catch (failure: Exception) { Result.failure(failure) }
            application.postRunnable { guarded {
                busy = false
                result.fold({ found ->
                    declarations = found
                    val problem = selectionProblem()
                    message = importFailure?.let { "导入失败：${it.message}。已刷新成功安装的插件。" }
                        ?: problem ?: "已选择 $selectedUi，可以开始游戏。"
                    if (startWhenValid && problem == null && importFailure == null) {
                        loading!!.value = 1f
                        status!!.setText("正在启动游戏…")
                        busy = true
                        launchAfterDraw = true
                        return@guarded
                    }
                }, { failure ->
                    declarations = emptyList()
                    message = "插件处理失败：${failure.message}。请检查文件后刷新。"
                })
                rebuild()
            } }
        }
    }

    private fun startGame() {
        // 此函数只从 postRunnable 进入，避免在控件派发事件时销毁其 Stage。
        if (uiPicked) DesktopPluginPicker.saveUi(selectedUi)
        System.setProperty("rw.ui", selectedUi)
        System.setProperty("rw.protocol", selectedProtocol)
        imports.shutdown()
        val glThread = Thread.currentThread()
        game = DesktopGameApplication(this) { message ->
            if (Thread.currentThread() === glThread) updateLoading(message)
        }.also { it.create() }
        closePicker()
        busy = false
    }

    /** 游戏启动前绘制选择界面，启动后将每帧渲染交给游戏宿主。 */
    override fun renderGame() {
        game?.let { it.render(); return }
        drawPicker()
        // 先交换加载画面，再在同一 GL 线程初始化游戏。
        if (launchAfterDraw) {
            launchAfterDraw = false
            Gdx.app.postRunnable { guarded { startGame() } }
        }
    }

    /** 将窗口新尺寸传给已启动的游戏，并更新仍在使用的选择界面视口。 */
    override fun resizeGame(width: Int, height: Int) {
        game?.resize(width, height)
        stage?.viewport?.update(width, height, true)
    }
    /** 仅在游戏已启动时将暂停通知转交给游戏宿主。 */
    override fun pauseGame() { game?.pause() }
    /** 仅在游戏已启动时将恢复通知转交给游戏宿主。 */
    override fun resumeGame() { game?.resume() }
    private fun closePicker() {
        // 游戏初始化成功后，输入已经移交给游戏宿主。
        if (stage != null && game == null) Gdx.input.inputProcessor = null
        HostResources.close({ stage?.dispose() }, { skin?.dispose() })
        stage = null; skin = null
        loading = null
        root = null; status = null; start = null; scroller = null
        focusOrder.clear(); declarations = emptyList()
    }
    /** 停止接收新的导入任务，并释放已创建的游戏宿主和选择界面。 */
    override fun disposeGame() {
        if (disposed) return
        disposed = true
        imports.shutdown()
        HostResources.close({ game?.dispose() }, { closePicker() })
    }
}
