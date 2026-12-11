package kim.der.relaycn.rwgdx.plugin

/** 按依赖逆序释放，收集异常后再抛出，保证一个插件失败不阻断音频及图形回收。 */
object HostResources {
    /** 按传入顺序执行全部清理动作，并在最后抛出收集到的首个异常。 */
    fun close(vararg actions: () -> Unit) {
        var failure: Throwable? = null
        actions.forEach { action ->
            try { action() } catch (error: Throwable) {
                val previous = failure
                if (previous == null) failure = error else if (previous !== error) previous.addSuppressed(error)
            }
        }
        failure?.let { throw it }
    }
}
