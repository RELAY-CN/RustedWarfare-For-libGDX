package kim.der.relaycn.rwgdx.ui

import kim.der.relaycn.rwframework.ui.*
import java.util.concurrent.atomic.AtomicReference

/** 为原版房间控件保留固定挂点，弹层沿用同一个 JNI 文档和输入焦点。 */
fun multiplayerDocument(source: String): String {
    val room = "id=\"battleroomPage\"" in source
    if (!room && "id=\"serverListData\"" !in source) return source
    val page = if (!room) source.replace(" onscroll=\"checkServerListScroll()\"", "")
        // 大厅会在进入时自动刷新目录，断线提示需留在列表更新范围之外。
        .replace("""<div id="serverListData">""", """<div id="lobbyMessage" style="color:#ffc785; word-break:break-word;"></div><div id="serverListData">""")
        .replace("refreshServerList(", "mp.refreshServers(")
        .replace(">Direct Join<", ">直接加入<").replace(">Host</button>", ">创建房间</button>")
        .replace(">Host</div>", ">房主</div>").replace(">Map</div>", ">地图</div>")
        .replace(">State</div>", ">连接</div>").replace(">Version</div>", ">版本</div>").replace(">Open</div>", ">密码</div>")
        .replace(">Refresh<", ">刷新<").replace(">Back<", ">返回<")
    else source
        .replace("class=\"musicControls\"", "class=\"hide\"")
        .replace("class=\"mainButtons gameOptionsDiv\"", "id=\"roomActions\" class=\"mainButtons gameOptionsDiv\"")
        .replace("class=\"mainButtons center\"", "id=\"teamActions\" class=\"mainButtons center\"")
        .replace("class=\"chatBoxMinimize\"", "class=\"hide\"")
        .replace("--Chat--", "聊天　按 Enter 发送")
    return page.replace("</head>", """<style>
        #mpDialog label, #mpDialog .styledText { color:white; font-effect:none; }
        #mpDialog .smallmessage { margin:12px auto; }
        #mpDialog #password, #mpDialog #joinPassword { display:inline-block; width:240px; height:32px; background-color:white; color:black; padding:5px; }
        #mpDialog .inputDiv { height:auto; padding-bottom:12px; }
        #mpDialog .mainBoxButtons, #mpDialog .mainButtons { margin-top:18px; }
        #mpDialog button { margin:8px; padding:8px 15px; color:white; background-color:#345264; font-size:20px; }
        #mpDialog button:hover, #mpDialog button:focus { background-color:#34765b; }
        #mpDialog .panelCloseButton { display:none; }
        #infoDiv { height:auto; line-height:1.3; text-align:center; margin:4px auto; }
        #mapImage { width:150px; max-height:158px; }
        #chatMessageInline { box-sizing:border-box; }
        #roomActions button, #teamActions button { margin:3px; padding:3px 10px; }
        </style></head>""").replace("</body>", """<div id="mpDialog"></div></body>""")
}

/** 原版初始资金选项，索引对应房间协议中的预设编号。 */
val roomCredits = listOf("默认", "0", "1 000", "2 000", "5 000", "10 000", "50 000", "100 000", "200 000")
/** 原版迷雾模式，索引对应房间协议中的模式编号。 */
val roomFog = listOf("无迷雾", "基础迷雾", "视野迷雾")
/** 原版开局单位选项，协议编号从 1 开始。 */
val roomUnits = listOf("标准", "小型部队", "三名工程师", "仅工程师", "实验型蜘蛛")

/** 只把快照中的编号写入脚本，房间和玩家提供的文本一律转义。 */
class OriginalMultiplayer(
    private val client: GameClient,
    private val dom: OriginalUiScriptHost,
    private val fragment: (String) -> String,
    private val submit: (GameCommand) -> Unit
) {
    private val messages = ArrayDeque<String>()
    private var dialog = ""
    private var address = ""
    private var refreshing: AtomicReference<GameContentResult?>? = null
    private var servers = emptyList<GameContentSnapshot.Server>()
    private val room get() = client.snapshot().room
    private fun value(id: String) = dom.getAttribute(id, "value").orEmpty()
    private fun checked(id: String) = dom.getAttribute(id, "checked") != null

    /** 换页时丢弃旧目录回调，避免回写已关闭的原生文档。 */
    fun loaded(page: String) {
        dialog = ""
        refreshing = null
        servers = emptyList()
        if (page != "gui/battleroom.rml") messages.clear()
        if (page == "gui/multiplayerLobby.rml" && client.snapshot().phase == GamePhase.CONNECTING) connecting()
    }

    /** 刷新当前文档或返回需要打开的新页面。两个渲染器分别管理原生文档及导航历史。 */
    fun onSnapshot(page: String, previous: GamePhase, phase: GamePhase): String? {
        when {
            phase == GamePhase.ROOM -> {
                if (page != "gui/battleroom.rml") return "battleroom.rml"
                refresh()
            }
            phase == GamePhase.CONNECTING && page == "gui/multiplayerLobby.rml" -> connecting()
            previous == GamePhase.CONNECTING && phase == GamePhase.MENU -> disconnected()
            phase == GamePhase.PAUSED && previous != phase -> return "settings.rml"
            phase == GamePhase.MENU -> return when (previous) {
                GamePhase.ROOM -> "multiplayerLobby.rml"
                GamePhase.PLAYING, GamePhase.PAUSED -> "mainMenu.rml"
                else -> null
            }
        }
        return null
    }

    /** 大厅和房间共用通知，聊天消息只追加到当前房间。 */
    fun onEvent(phase: GamePhase, event: GameEvent) {
        if (phase == GamePhase.PLAYING) return
        when (event) {
            is GameEvent.Chat -> if (phase == GamePhase.ROOM) message("${event.playerName}　${event.message}")
            is GameEvent.Notice -> message("${event.title}　${event.message}")
            is GameEvent.Error -> message(event.message, failure = true)
            is GameEvent.Loading -> Unit
        }
    }

    private fun show(name: String, body: String) {
        dialog = name
        dom.setInnerRml("mpDialog", """
            <div style="position:absolute; top:0; left:0; width:100%; height:100%; background-color:#000a; z-index:100;">
              <div style="position:absolute; top:9%; left:9%; width:82%; max-height:82%; overflow-y:auto; box-sizing:border-box;
                padding:30px; border:1px #879fa9; background-color:#1c2b34; color:white; font-size:20px; text-align:center;">
                $body<div id="mpError" style="color:#ffc785; margin-top:12px; word-break:break-word;"></div>
              </div>
            </div>
        """)
    }

    private fun close() {
        dialog = ""
        dom.setInnerRml("mpDialog", "")
    }

    /** 处理返回键或回车键，返回当前弹层或房间是否消费了输入。 */
    fun key(back: Boolean): Boolean {
        when {
            back && client.snapshot().phase == GamePhase.CONNECTING -> submit(GameCommand.CancelJoin)
            back && dialog.isNotEmpty() -> close()
            back && client.snapshot().phase == GamePhase.ROOM -> confirmLeave()
            back -> return false
            dialog == "join" -> join(value("joinAddress"))
            dialog.isNotEmpty() || client.snapshot().phase != GamePhase.ROOM -> return false
            else -> chat(value("chatMessageInline"))
        }
        return true
    }

    private fun confirmLeave() = show("leave", """
        <h3>离开房间？</h3>
        <p>${if (room?.localIsHost == true) "离开后将关闭房间，所有玩家都会断开连接。" else "将断开与房主的连接。"}</p>
        <button class="boxButton" onclick="closePopup()">取消</button>
        <button class="boxButton" onclick="mp.disconnect()">确认离开</button>""")

    private fun refreshServers() {
        if (refreshing != null) return
        val service = client as? GameContent
        if (service == null || GameContentCapability.SERVER_DIRECTORY !in service.content().capabilities) {
            dom.setInnerRml("serverListData", "当前宿主未提供服务器目录")
            dom.setAttribute("refreshButton", "disabled", "disabled")
            return
        }
        servers = emptyList()
        dom.setInnerRml("serverListData", "正在刷新…")
        // 仅本页轮询完成标记。切页、重建或销毁后，旧回调没有访问 JNI 文档的途径。
        val result = AtomicReference<GameContentResult?>()
        refreshing = result
        service.request(GameContentRequest.RefreshServers, result::set)
    }

    /** 在界面线程应用最新一次目录刷新结果。 */
    fun update() {
        val result = refreshing?.get() ?: return
        refreshing = null
        if (result is GameContentResult.Rejected) {
            dom.setInnerRml("serverListData", escapeRml(result.reason))
            return
        }
        servers = (client as GameContent).content().servers
        dom.setInnerRml("serverListData", servers.mapIndexed { index, server ->
            val action = if (server.unavailableReason == null) """ onclick="mp.server($index)"""" else ""
            val status = escapeRml(server.unavailableReason ?: "直连")
            val password = if (server.passwordRequired) "需要" else "无"
            """<div class="serverRow serverRowData"$action>
                <div class="cell rState">$status</div><div class="cell rHost">${escapeRml(server.title)}</div><div class="cell rPlayers">${server.players}/${server.maxPlayers}</div><div class="cell rMap">${escapeRml(server.mapTitle)}</div><div class="cell rVersion">${escapeRml(server.version)}</div><div class="cell rOpen">$password</div>
            </div>"""
        }.joinToString("").ifEmpty { "暂无服务器" })
    }

    private fun directJoin() {
        show("join", """
            <h3>直接加入</h3>
            <div style="margin:16px;">服务器地址（可附端口）</div>
            <input id="joinAddress" type="text" style="width:80%;" value="${escapeRml(address)}"/>
            <div style="margin:16px;">房间密码（可选）</div>
            <input id="joinPassword" type="password" style="width:80%;" value=""/>
            <div class="mainBoxButtons">
              <button class="boxButton" onclick="closePopup()">取消</button>
              <button class="boxButton" onclick="joinServer(getValueById('joinAddress'))">加入</button>
            </div>""")
    }

    private fun join(target: String) {
        address = target.trim()
        val name = value("username").trim()
        if (name.isBlank() || address.isBlank()) return message("请填写玩家名称和服务器地址", failure = true)
        submit(GameCommand.JoinServer(address, name, value("joinPassword").ifEmpty { null }))
    }

    private fun connecting() = show("connecting", """<p>正在连接 ${escapeRml(address)}</p>
        <button class="boxButton" onclick="cancelJoin()">取消连接</button>""")

    private fun disconnected() {
        if (dialog == "connecting") directJoin()
    }

    /** 在当前弹层、大厅或聊天区域显示转义后的纯文本。 */
    fun message(text: String, failure: Boolean = false) {
        val escaped = escapeRml(text)
        if (failure) disconnected()
        when {
            failure && dialog.isNotEmpty() -> dom.setInnerRml("mpError", escaped)
            dom.getInnerRml("chatLogHistory") != null -> {
                messages.addFirst("<div>$escaped</div>")
                if (messages.size > 80) messages.removeLast()
                renderChat()
            }
            dom.getInnerRml("lobbyMessage") != null -> dom.setInnerRml("lobbyMessage", escaped)
        }
    }

    private fun renderChat() = dom.setInnerRml("chatLogHistory", messages.joinToString(""))
    private fun chat(text: String) {
        if (text.isBlank()) return
        submit(GameCommand.SendChat(text))
        dom.setAttribute("chatMessageInline", "value", "")
    }

    private fun refresh() {
        val current = room ?: return
        val config = current.options
        // 只有本地资源目录中已知的地图才允许发起图片请求。
        val map = client.snapshot().maps.find { it.id == config.mapId }
        val title = map?.title ?: config.mapId
        val credits = roomCredits.getOrNull(config.startingCredits) ?: config.startingCredits.toString()
        val fog = roomFog.getOrNull(config.fog).orEmpty()
        dom.setInnerRml("infoDiv", "${escapeRml(title)}　·　$fog　·　初始资金 $credits　·　收入 ${config.incomeMultiplier}×")
        dom.setAttribute("mapImage", "src", map?.id?.let { "thumbnail:assets:${it.removeSuffix(".tmx")}_map.png" }.orEmpty())
        fun button(script: String, text: String) = """<button onclick="$script">$text</button>"""
        dom.setInnerRml("roomActions", buildString {
            append(button("mp.multiplayerBackPrompt()", "离开房间"))
            if (current.localIsHost) {
                append("　" + button("mp.showMapSelect()", "选地图"))
                append("　" + button("mp.gameOptionsGet()", "游戏规则"))
            }
            if (current.canStart) append("　" + button("mp.multiplayerStart()", "开始游戏"))
        })
        dom.setInnerRml("teamActions", button("mp.showPlayerConfigForSelf()", "更换队伍"))
        dom.setInnerRml("tableListData", current.players.joinToString("") { player ->
            val action = if (current.localIsHost || player.local) """ onclick="mp.player(${player.id})"""" else ""
            val team = if (player.spectator) "观战" else (player.team + 1).toString()
            """<div class="tableRow tableRowData"$action>
                <div class="ctext cell rName">${escapeRml(player.name)}${if (player.local) "（我）" else ""}</div>
                <div class="ctext cell rSpawnPoint">${player.id + 1}</div>
                <div class="ctext cell rTeam">$team</div><div class="ctext cell rPing">—</div>
            </div>"""
        })
        renderChat()
    }

    private fun player(id: Int) {
        val target = room?.players?.find { it.id == id } ?: return message("玩家已离开")
        show("team", """
            <h3>${escapeRml(target.name)}</h3>
            <select id="playerTeam" style="width:60%;">
                <option value="-1">自动分队</option>
                ${(0..9).joinToString("") { """<option value="$it">队伍 ${it + 1}</option>""" }}
                <option value="-3">观战</option>
            </select>
            <div class="mainBoxButtons">
              <button class="boxButton" onclick="mp.team($id)">应用</button>
              <button class="boxButton" onclick="closePopup()">取消</button>
            </div>""")
        dom.setAttribute("playerTeam", "value", if (target.spectator) "-3" else target.team.toString())
    }

    private fun maps() {
        if (room?.localIsHost != true) return message("只有房主可以更换地图")
        val choices = client.snapshot().maps.mapIndexed { index, map ->
            """<button class="boxButton" style="display:block; margin:6px auto;" onclick="mp.map($index)">${escapeRml(map.title)}</button>"""
        }
        show("maps", """<button class="boxButton" onclick="closePopup()">返回房间</button>${choices.joinToString("")}""")
    }

    private fun options() {
        val config = room?.options ?: return
        val markup = fragment("battleroom_gameoptions.rml")
            .replace(">Fog Mode<", ">战争迷雾<").replace(">No Fog<", ">无迷雾<")
            .replace(">Basic Fog<", ">基础迷雾<").replace(">LOS Fog<", ">视野迷雾<")
            .replace(">Default<", ">默认<")
        // 选图由房间缩略图负责。原片段的自定义地图和存档类型不属于内置地图目录。
        show("options", markup.replace(Regex("""(?s)<div class="selectDiv bigger typeSelectorWrap">.*?mp.showMapSelect\(\).*?</div>"""), ""))
        dom.setInnerRml("startingUnitsWrap", """<select id="startingUnits">""" +
            roomUnits.mapIndexed { i, text -> """<option value="${i + 1}">$text</option>""" }.joinToString("") + "</select>")
        // 自定义规则可能不在原版预设里。保留原值，修改其他字段时不能覆盖它。
        fun select(id: String, number: Number) {
            val value = number.toString().removeSuffix(".0")
            val options = checkNotNull(dom.getInnerRml(id))
            if ("value=\"$value\"" !in options) dom.setInnerRml(id, """$options<option value="$value">$value</option>""")
            dom.setAttribute(id, "value", value)
        }
        select("aiDifficulty", config.aiDifficulty)
        select("startingCredits", config.startingCredits)
        select("startingUnits", config.startingUnits)
        select("fogMode", config.fog)
        select("incomeMultiplier", config.incomeMultiplier)
        dom.setAttribute("noNukes", "checked", config.noNukes.toString())
        dom.setAttribute("sharedControl", "checked", config.sharedControl.toString())
    }

    private fun applyOptions() {
        val current = room?.options ?: return
        submit(GameCommand.ConfigureRoom(current.copy(
            aiDifficulty = value("aiDifficulty").toInt(), startingCredits = value("startingCredits").toInt(),
            startingUnits = value("startingUnits").toInt(), fog = value("fogMode").toInt(),
            incomeMultiplier = value("incomeMultiplier").toFloat(), noNukes = checked("noNukes"),
            sharedControl = checked("sharedControl")
        )))
    }

    /** 分发原版联机页面的脚本调用，拒绝未知动作。 */
    fun invoke(name: String, args: List<Any?>) {
        when (name) {
            "mp.refreshServers" -> refreshServers()
            "mp.server" -> {
                val server = servers.getOrNull((args.single() as Double).toInt()) ?: return
                if (server.unavailableReason != null) return
                address = server.address
                val name = value("username").trim()
                if (server.passwordRequired || name.isBlank()) directJoin()
                else submit(GameCommand.JoinServer(address, name))
            }
            "directJoinPopup" -> directJoin()
            "joinServer" -> join(args.single() as String)
            "cancelJoin" -> submit(GameCommand.CancelJoin)
            "createAndShowPopup" -> {
                require(args.first() == "multiplayerLobby_hostgame.rml")
                show("host", fragment("multiplayerLobby_hostgame.rml")
                    .replace("Use active mods (Players joining will require the same mods)", "启用当前模组（所有玩家需安装相同模组）")
                    .replace("Require Password:", "房间密码（可选）")
                    .replace("type=\"text\"", "type=\"password\"")
                    .replace(">Cancel<", ">取消<").replace(">Host Private<", ">创建私有房间<").replace(">Host Public<", ">公开房间<"))
            }
            "closePopup" -> close()
            "hostStartFromPopup" -> {
                val player = value("username").trim()
                if (player.isEmpty()) return message("请填写玩家名称", failure = true)
                submit(GameCommand.HostRoom(player, value("password").ifEmpty { null }, args.single() == true, checked("useMods")))
            }
            "mp.battleroomSetup" -> refresh()
            "mp.multiplayerBackPrompt" -> confirmLeave()
            "mp.disconnect" -> if (dialog == "leave") {
                close()
                submit(GameCommand.LeaveGame())
            }
            "mp.multiplayerStart" -> submit(GameCommand.StartGame)
            "mp.showMapSelect" -> maps()
            "mp.map" -> {
                val map = client.snapshot().maps[(args.single() as Double).toInt()]
                submit(GameCommand.ConfigureRoom((room?.options ?: return).copy(mapId = map.id)))
                close()
            }
            "mp.gameOptionsGet" -> options()
            "mp.gameOptionsPush" -> applyOptions()
            "mp.showPlayerConfigForSelf" -> room?.players?.find { it.local }?.let { player(it.id) }
            "mp.player" -> player((args.single() as Double).toInt())
            "mp.team" -> {
                val team = value("playerTeam").toInt()
                submit(GameCommand.SetPlayerTeam((args.single() as Double).toInt(), team, team == -3))
                close()
            }
            "sendChatMessage" -> chat(args.single() as String)
            else -> error("未实现的原版 RML 脚本 $name")
        }
    }
}
