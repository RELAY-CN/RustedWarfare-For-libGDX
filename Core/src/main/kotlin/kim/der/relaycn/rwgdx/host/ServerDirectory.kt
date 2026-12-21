package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.ui.GameContentCapability.SERVER_DIRECTORY
import kim.der.relaycn.rwframework.ui.GameContentResult
import kim.der.relaycn.rwframework.ui.GameContentSnapshot
import kim.der.relaycn.rwframework.ui.GameContentSnapshot.Server
import kim.der.relaycn.rwframework.ui.UiHost

/** 两端原版目录均并发请求多个节点。状态只在宿主队列变更，读取快照不触发网络或磁盘访问。 */
class ServerDirectory : AutoCloseable {
    private class Request(val changed: () -> Unit, val completion: (GameContentResult) -> Unit) {
        val started = System.nanoTime()
    }
    private var pending: Request? = null
    @Volatile private var directory = GameContentSnapshot()

    /** 与本地目录分开保存，避免刷存档时丢失联网结果。 */
    fun content(local: GameContentSnapshot): GameContentSnapshot {
        val current = directory
        return local.copy(capabilities = local.capabilities + SERVER_DIRECTORY, servers = current.servers,
            loading = local.loading + current.loading, errors = local.errors + current.errors)
    }

    /** 只接收当前请求的首次完成通知，原版后台线程不直接接触插件。 */
    fun refresh(host: UiHost, changed: () -> Unit, completion: (GameContentResult) -> Unit,
                start: (Runnable) -> Unit, read: () -> List<Server>) {
        if (pending != null) return completion(GameContentResult.Rejected("正在刷新服务器列表"))
        val request = Request(changed, completion)
        pending = request
        directory = GameContentSnapshot(loading = setOf(SERVER_DIRECTORY))
        try {
            changed()
            if (pending !== request) return
            start(Runnable {
                host.post(Runnable {
                    if (pending === request) {
                        val servers = try { read() } catch (failure: Exception) {
                            finish(error = failure.message ?: failure.toString())
                            return@Runnable
                        }
                        finish(servers)
                    }
                })
            })
        } catch (failure: Exception) {
            if (pending !== request) throw failure
            finish(error = failure.message ?: failure.toString())
        }
    }

    private fun finish(servers: List<Server> = emptyList(), error: String? = null) {
        val request = pending ?: return
        pending = null
        directory = if (error == null) GameContentSnapshot(servers = servers)
            else GameContentSnapshot(errors = mapOf(SERVER_DIRECTORY to error))
        try { request.changed() }
        finally { request.completion(if (error == null) GameContentResult.Success else GameContentResult.Rejected(error)) }
    }

    /** 原版在线程启动失败时可能没有回调，沿用宿主逐帧的超时检查。 */
    fun poll(now: Long) {
        val request = pending ?: return
        if (now - request.started >= TIMEOUT_NANOS) finish(error = "刷新服务器列表超时")
    }

    override fun close() = finish(error = "客户端已关闭")

    companion object {
        private const val TIMEOUT_NANOS = 30_000_000_000L
        private val directHost = Regex("[A-Za-z0-9._-]+")

        /** 目录只提供直连地址。不能把中转邀请码或特殊前缀当成普通主机交给原版解析。 */
        fun server(id: String, title: String?, host: String?, port: Int, relay: Boolean, map: String?,
                   players: Int, capacity: Int, password: Boolean, version: String?): Server {
            val reason = when {
                relay -> "此房间需要中转邀请"
                host == null || !directHost.matches(host) || port !in 1..65535 -> "无效的直连地址"
                else -> null
            }
            return Server(id, title?.ifBlank { null } ?: id, if (reason == null) "$host:$port" else "",
                map.orEmpty(), players.coerceAtLeast(0), capacity.coerceAtLeast(0), password, version.orEmpty(), reason)
        }
    }
}
