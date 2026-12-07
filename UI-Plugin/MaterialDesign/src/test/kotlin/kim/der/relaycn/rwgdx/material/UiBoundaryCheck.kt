package kim.der.relaycn.rwgdx.material

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.Net
import java.lang.reflect.Proxy
import kim.der.relaycn.rwframework.ui.*
import kim.der.relaycn.rwgdx.ui.DefaultGameUi
import kim.der.relaycn.rwgdx.ui.GameUiKeyBinding
import kim.der.relaycn.rwgdx.ui.GameUiLayout

/** 无图形上下文验证能力门禁、回调生命周期、导航断点和按键输入。 */
object UiBoundaryCheck {
    @JvmStatic fun main(args: Array<String>) {
        check(GameContentSnapshot.KeyStroke("A", control = true, shift = true) == GameUiKeyBinding.parse(" ctrl + SHIFT + a "))
        listOf("CTRL", "CTRL++A", "CTRL+CTRL+A", "META+A", "A+B").forEach {
            check(runCatching { GameUiKeyBinding.parse(it) }.isFailure) { "必须拒绝无效按键：$it" }
        }
        check(!GameUiLayout.HIG.usesSidebar(375f))
        check(!GameUiLayout.FLUENT.usesSidebar(375f))
        check(GameUiLayout.HIG.usesSidebar(1024f))
        check(GameUiLayout.FLUENT.usesSidebar(800f))
        check(!GameUiLayout.MATERIAL.usesSidebar(1440f))
        var capabilities = emptySet<GameContentCapability>()
        var requests = 0
        var completion: ((GameContentResult) -> Unit)? = null
        val client = object : GameClient, GameContent {
            override fun snapshot() = GameSnapshot()
            override fun subscribe(listener: GameListener): Subscription = error("无需订阅")
            override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) = error("不应提交旧命令")
            override fun content() = GameContentSnapshot(capabilities = capabilities)
            override fun request(request: GameContentRequest, done: (GameContentResult) -> Unit) { requests++; completion = done }
        }
        val ui = DefaultGameUi(MaterialUiTheme, GameUiLayout.MATERIAL)
        fun field(name: String) = DefaultGameUi::class.java.getDeclaredField(name).apply { isAccessible = true }
        val settingPage = DefaultGameUi::class.java.getDeclaredMethod("settingPage", String::class.java).apply { isAccessible = true }
        mapOf("masterVolume" to GamePage.AUDIO, "renderVsync" to GamePage.GRAPHICS,
            "scrollSpeed" to GamePage.CONTROLS, "aiDifficulty" to GamePage.GAMEPLAY,
            "pluginSetting" to GamePage.ADVANCED).forEach { (id, expected) ->
            check(expected == settingPage.invoke(ui, id))
        }
        val settingsPage = field("page").type.enumConstants.single { it.toString() == "SETTINGS" }
        field("page").set(ui, settingsPage)
        field("settingsGroup").set(ui, GamePage.CONTROLS)
        val openContent = DefaultGameUi::class.java.getDeclaredMethod("openContent", GamePage::class.java).apply { isAccessible = true }
        openContent.invoke(ui, GamePage.KEY_BINDINGS)
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        check(settingsPage == field("page").get(ui)) { "按键页应返回进入它的设置分类" }
        check(GamePage.CONTROLS == field("settingsGroup").get(ui))
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        check(settingsPage == field("page").get(ui))
        check(null == field("settingsGroup").get(ui)) { "设置子页应先返回分类页" }
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        check("HOME" == field("page").get(ui).toString())
        val priorNet = Gdx.net
        val opened = mutableListOf<String>()
        var browserAvailable = true
        Gdx.net = Proxy.newProxyInstance(Net::class.java.classLoader, arrayOf(Net::class.java)) { _, method, args ->
            check("openURI" == method.name)
            opened.add(args[0] as String)
            browserAvailable
        } as Net
        try {
            val openLink = DefaultGameUi::class.java.getDeclaredMethod("openAboutLink", String::class.java).apply { isAccessible = true }
            listOf("javascript:alert(1)", "file:///tmp/test", "https://", "not a url").forEach { openLink.invoke(ui, it) }
            check(opened.isEmpty()) { "不安全或无效链接不能交给系统处理" }
            openLink.invoke(ui, "https://example.org/about")
            check(listOf("https://example.org/about") == opened)
            browserAvailable = false
            openLink.invoke(ui, "https://example.org/about")
            check(field("error").getBoolean(ui))
            check(field("status").get(ui).toString().contains("无法打开浏览器"))
        } finally { Gdx.net = priorNet }
        field("client").set(ui, client)
        field("host").set(ui, object : UiHost {
            override val width = 375
            override val height = 800
            override val density = 1f
            override fun post(action: Runnable) = action.run()
            override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) = error("无需输入")
            override fun requestExit() = Unit
        })
        val request = DefaultGameUi::class.java.getDeclaredMethod("requestContent", GameContentRequest::class.java).apply { isAccessible = true }
        request.invoke(ui, GameContentRequest.RefreshServers)
        check(requests == 0)
        check(field("error").getBoolean(ui))
        capabilities = setOf(GameContentCapability.SERVER_DIRECTORY)
        request.invoke(ui, GameContentRequest.RefreshServers)
        request.invoke(ui, GameContentRequest.RefreshServers)
        check(requests == 1) { "异步操作期间不能重复提交" }
        completion!!(GameContentResult.Rejected("目录不可达"))
        check(field("status").get(ui) == "目录不可达")
        check(!field("pending").getBoolean(ui))
        request.invoke(ui, GameContentRequest.RefreshServers)
        ui.close()
        completion!!(GameContentResult.Success)
        check(field("status").get(ui) == "正在处理…") { "关闭后的回调不能更新界面" }
        println("UI boundary checks passed")
    }
}
