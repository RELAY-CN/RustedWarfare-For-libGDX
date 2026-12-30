package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.ui.GameContentCapability.SERVER_DIRECTORY
import kim.der.relaycn.rwframework.ui.GameContentResult
import kim.der.relaycn.rwframework.ui.GameContentSnapshot
import kim.der.relaycn.rwframework.ui.GameContentSnapshot.Server
import kim.der.relaycn.rwframework.ui.UiHost
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** 两端原版目录均并发请求多个节点。状态只在宿主队列变更，读取快照不触发网络或磁盘访问。 */
class ServerDirectory : AutoCloseable {
    private class Request(val changed: () -> Unit, val completion: (GameContentResult) -> Unit) {
        val started = System.nanoTime()
    }
    private val lookups = mutableMapOf<String, Lookup>()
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
        lookups.clear()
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
        if (error != null) lookups.clear()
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

    /** 捕获选中房间的查询参数，避免连接线程访问后续刷新的目录。 */
    fun lookup(address: String): Lookup? {
        require(!address.startsWith("get|")) { "请输入服务器的直接地址" }
        if (!address.startsWith(ROOM_PREFIX)) return null
        return requireNotNull(lookups[address]) { "房间已失效，请刷新服务器列表" }
    }

    /** 仅在连接线程等待原版目录给出直连端点。超时和取消由宿主的同一次连接管理。 */
    class Lookup(val id: String, val queryId: Int) {
        fun resolve(deadline: Long, start: ((Result<String>) -> Unit) -> Unit): String {
            val response = ArrayBlockingQueue<Result<String>>(1)
            start { response.offer(it) }
            val endpoint = response.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                ?.getOrThrow() ?: error("查询房间地址超时")
            val host = endpoint.substringBeforeLast(':', "")
            val port = endpoint.substringAfterLast(':').toIntOrNull()
            require(validHost(host) && port != null && port in 1..65535) { "目录返回的房间地址无效" }
            return endpoint
        }
    }

    /** 优先使用公开地址。原版目录的查询编号只用于取回未公开的地址。 */
    fun server(id: String, title: String?, host: String?, port: Int, queryId: Int, map: String?,
               players: Int, capacity: Int, password: Boolean, version: String?): Server {
        val address = when {
            port !in 1..65535 -> ""
            validHost(host) -> "$host:$port"
            queryId > 0 && id.isNotBlank() -> (ROOM_PREFIX + id).also { lookups[it] = Lookup(id, queryId) }
            else -> ""
        }
        return Server(id, title?.ifBlank { null } ?: id, address,
            map.orEmpty(), players.coerceAtLeast(0), capacity.coerceAtLeast(0), password, version.orEmpty(),
            if (address.isEmpty()) "无效的直连地址" else null)
    }

    private companion object {
        const val TIMEOUT_NANOS = 30_000_000_000L
        const val ROOM_PREFIX = "房间 #"
        val directHost = Regex("[A-Za-z0-9_-]+(?:[.][A-Za-z0-9_-]+)*")

        fun validHost(host: String?): Boolean = host != null && host != "0.0.0.0" && host != "0" && directHost.matches(host)
    }
}
