package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.ui.*
import java.io.IOException

/** 两个平台的原版 1.15 引擎生成同一组菜单 ID。操作经当前协议客户端提交。 */
class InGameMenu(
    private val client: GameClient,
    private val host: UiHost,
    private val message: (String) -> Unit,
    private val confirm: (String, Boolean, (Decision?) -> Unit) -> Unit,
    private val exportMap: (String) -> Unit,
    private val reinvite: (() -> Unit)? = null,
) {
    /** 取消由 null 表示。只有房主断开连接时提供第二个操作。 */
    enum class Decision { ACCEPT, RETURN_TO_ROOM }

    private var generation = 0L

    /** 离开对局时使输入和确认结果失效，即使下一局已经开始。 */
    fun invalidate() { generation++ }

    /** 返回 false 表示操作需要由平台引擎本身处理。 */
    fun select(option: Int): Boolean {
        val state = client.snapshot()
        if (state.phase != GamePhase.PLAYING && !(state.phase == GamePhase.PAUSED && option in 20..21)) return true
        val isHost = state.room?.localIsHost == true
        when (option) {
            2 -> submit(GameCommand.PauseGame)
            10, 15, 19 -> {
                val title = when {
                    option == 19 -> "确定投降？"
                    option == 10 && !isHost -> "确定断开连接？"
                    else -> "确定退出当前对局？"
                }
                val canReturn = option == 10 && isHost
                confirm(title, canReturn, once { decision ->
                    when (decision) {
                        Decision.ACCEPT -> submit(if (option == 19) GameCommand.SendChat("-surrender") else GameCommand.LeaveGame())
                        Decision.RETURN_TO_ROOM -> if (canReturn) returnToRoom()
                    }
                })
            }
            12 -> prompt("存档名称") { name ->
                val content = client as? GameContent ?: return@prompt message("当前协议未提供存档服务")
                val current = generation
                content.request(GameContentRequest.SaveGame(name)) { result ->
                    feedback(current, if (result is GameContentResult.Rejected) result.reason else "游戏已保存")
                }
            }
            13, 16 -> prompt(if (option == 16) "队伍消息" else "聊天") { submit(GameCommand.SendChat(it, option == 16)) }
            14 -> message(state.room?.players?.joinToString("\n") {
                "${it.id + 1}. ${it.name}  " + if (it.spectator) "观战" else "队伍 ${it.team + 1}"
            }?.ifBlank { null } ?: "当前没有玩家")
            17 -> reinvite?.invoke()
            18 -> prompt("导出地图", ::export)
            20 -> submit(GameCommand.LeaveGame())
            21 -> returnToRoom()
            else -> return false
        }
        return true
    }

    private fun returnToRoom() {
        if (client.snapshot().room?.localIsHost == true) submit(GameCommand.ReturnToRoom)
        else message("仅房主可结束联网对局")
    }

    private fun export(name: String) {
        try {
            val base = name.removeSuffix(".tmx")
            require(base.isNotBlank() && !base.endsWith('.') && base.none { it.isISOControl() || it in "/\\:*?\"<>|" }) { "地图名称含有无效字符" }
            exportMap(base)
            message("地图已导出：$base.tmx")
        } catch (failure: Exception) {
            if (failure !is IOException && failure !is IllegalArgumentException && failure !is IllegalStateException && failure !is SecurityException) throw failure
            message("地图导出失败：${failure.message}")
        }
    }

    private fun prompt(title: String, accept: (String) -> Unit) {
        host.requestTextInput(title, "", once { value ->
            if (value.isBlank()) message("$title 不能为空") else accept(value.trim())
        })
    }

    private fun <T : Any> once(accept: (T) -> Unit): (T?) -> Unit {
        val current = ++generation
        return { value ->
            if (generation == current) {
                generation++
                if (value != null && client.snapshot().phase == GamePhase.PLAYING) accept(value)
            }
        }
    }

    private fun feedback(current: Long, text: String) = host.post(Runnable {
        if (current == generation && client.snapshot().phase == GamePhase.PLAYING) message(text)
    })

    private fun submit(command: GameCommand) {
        val current = generation
        client.submit(command) { result ->
            if (result is CommandResult.Rejected) feedback(current, result.message)
        }
    }
}
