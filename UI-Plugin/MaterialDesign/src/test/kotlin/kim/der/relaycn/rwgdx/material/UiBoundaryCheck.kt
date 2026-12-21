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
        // 断点按内容区算，侧栏出现时不能挤出第二列。
        for (layout in GameUiLayout.entries) {
            check(!layout.pairsActions(375f))
            check(layout.pairsActions(1024f))
        }
        check(GameUiLayout.MATERIAL.pairsActions(608f))
        check(!GameUiLayout.MATERIAL.pairsActions(607f))
        check(GameUiLayout.FLUENT.pairsActions(759f))
        check(!GameUiLayout.FLUENT.pairsActions(760f))
        check(!GameUiLayout.HIG.usesSidebar(959f) && GameUiLayout.HIG.usesSidebar(960f))
        var capabilities = emptySet<GameContentCapability>()
        var requests = 0
        lateinit var completeRequest: (GameContentResult) -> Unit
        val client = object : GameClient, GameContent {
            override fun snapshot() = GameSnapshot()
            override fun subscribe(listener: GameListener): Subscription = error("无需订阅")
            override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) = error("不应提交旧命令")
            override fun content() = GameContentSnapshot(capabilities = capabilities)
            override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) {
                requests++
                completeRequest = completion
            }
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
        var answer: ((String?) -> Unit)? = null
        field("host").set(ui, object : UiHost {
            override val width = 375
            override val height = 800
            override val density = 1f
            override fun post(action: Runnable) = action.run()
            override fun requestTextInput(title: String, initialText: String, completed: (String?) -> Unit) { answer = completed }
            override fun requestExit() = Unit
        })
        val prompt = DefaultGameUi::class.java.declaredMethods.single { it.name == "prompt" }.apply { isAccessible = true }
        val joinPage = field("page").type.enumConstants.single { it.toString() == "JOIN" }
        val open = DefaultGameUi::class.java.getDeclaredMethod("open", field("page").type).apply { isAccessible = true }
        open.invoke(ui, joinPage)
        field("password").set(ui, "old")
        prompt.invoke(ui, "房间密码", "", { value: String -> field("password").set(ui, value) })
        openContent.invoke(ui, GamePage.MULTIPLAYER)
        open.invoke(ui, joinPage)
        checkNotNull(answer)("late")
        check("" == field("password").get(ui)) { "重新打开连接表单后不应保留旧密码或接收过期输入" }
        ui.input(UiInput.KeyDown(Input.Keys.ESCAPE))
        check("CONTENT" == field("page").get(ui).toString()) { "应回到多人游戏页" }
        openContent.invoke(ui, GamePage.SERVERS)
        open.invoke(ui, joinPage)
        field("pending").setBoolean(ui, true)
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        check(joinPage == field("page").get(ui)) { "提交连接后不能提前离开" }
        field("pending").setBoolean(ui, false)
        field("password").set(ui, "old")
        field("address").set(ui, "localhost")
        ui.onSnapshot(GameSnapshot(phase = GamePhase.CONNECTING))
        ui.onEvent(GameEvent.Error("测试拒绝"))
        ui.onSnapshot(GameSnapshot())
        check(joinPage == field("page").get(ui) && "" == field("password").get(ui))
        check("localhost" == field("address").get(ui) && "测试拒绝" == field("status").get(ui))
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        check("CONTENT" == field("page").get(ui).toString() && GamePage.SERVERS == (field("navigation").get(ui) as GameNavigation).page)
        val request = DefaultGameUi::class.java.getDeclaredMethod("requestContent", GameContentRequest::class.java).apply { isAccessible = true }
        request.invoke(ui, GameContentRequest.RefreshServers)
        check(requests == 0)
        check(field("error").getBoolean(ui))
        capabilities = setOf(GameContentCapability.SERVER_DIRECTORY)
        request.invoke(ui, GameContentRequest.RefreshServers)
        request.invoke(ui, GameContentRequest.RefreshServers)
        check(requests == 1) { "异步操作期间不能重复提交" }
        check(!field("pending").getBoolean(ui)) { "目录刷新不应阻止手动直连" }
        completeRequest(GameContentResult.Rejected("目录不可达"))
        check(field("status").get(ui) == "目录不可达")
        check(!field("pending").getBoolean(ui))
        request.invoke(ui, GameContentRequest.RefreshServers)
        open.invoke(ui, joinPage)
        completeRequest(GameContentResult.Rejected("过期错误"))
        check("过期错误" != field("status").get(ui)) { "目录请求不能覆盖其他页面的状态" }
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        request.invoke(ui, GameContentRequest.RefreshServers)
        ui.input(UiInput.KeyDown(Input.Keys.BACK))
        check(GamePage.MULTIPLAYER == (field("navigation").get(ui) as GameNavigation).page)
        check("" == field("status").get(ui)) { "返回联机页时应撤下服务器刷新提示" }
        completeRequest(GameContentResult.Rejected("过期错误"))
        check("" == field("status").get(ui)) { "迟到的目录错误不应覆盖联机页" }

        val room = RoomSnapshot(true, RoomOptions(), emptyList(), true)
        ui.onSnapshot(GameSnapshot(phase = GamePhase.ROOM, room = room))
        ui.onEvent(GameEvent.Chat(1, "队友", "消息", teamOnly = true))
        field("chatDraft").set(ui, "草稿")
        field("teamChat").setBoolean(ui, true)
        ui.onSnapshot(GameSnapshot(phase = GamePhase.ROOM, room = room.copy(canStart = false)))
        val chat = field("messages").get(ui) as Collection<*>
        check(1 == chat.size && "草稿" == field("chatDraft").get(ui))
        ui.onSnapshot(GameSnapshot())
        ui.onEvent(GameEvent.Chat(1, "队友", "迟到的消息"))
        check(chat.isEmpty() && "" == field("chatDraft").get(ui) && !field("teamChat").getBoolean(ui)) {
            "离房后不得保留聊天记录、草稿或队伍频道"
        }
        openContent.invoke(ui, GamePage.SERVERS)
        request.invoke(ui, GameContentRequest.RefreshServers)
        ui.close()
        completeRequest(GameContentResult.Success)
        check(field("status").get(ui) == "正在刷新服务器列表…") { "关闭后的回调不能更新界面" }
        println("UI boundary checks passed")
    }
}
