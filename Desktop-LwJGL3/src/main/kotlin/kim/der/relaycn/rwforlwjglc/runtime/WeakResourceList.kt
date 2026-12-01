package kim.der.relaycn.rwforlwjglc.runtime

import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.Collections

/** 热重载表只保存弱引用，扫描时的快照持有本轮要检查的纹理。 */
class WeakResourceList : java.util.AbstractCollection<Any>() {
    private val queue = ReferenceQueue<Any>()
    private val entries = ArrayList<WeakReference<Any>>()

    private fun reap() {
        // 收到回收通知后才扫描索引，一次清掉同批失效项。
        if (queue.poll() == null) {
            return
        }
        while (queue.poll() != null) { /* 下面一次扫描处理本批通知。 */ }
        entries.removeIf { it.get() == null }
    }

    @Synchronized
    fun snapshot(): List<Any> {
        reap()
        return entries.mapNotNull { it.get() }
    }

    @Synchronized
    override fun add(element: Any): Boolean {
        reap()
        entries.add(WeakReference(element, queue))
        return true
    }

    override val size: Int get() = snapshot().size

    @Synchronized
    override fun remove(element: Any): Boolean {
        reap()
        return entries.removeIf { it.get() === element }
    }

    @Synchronized
    override fun clear() {
        entries.clear()
        while (queue.poll() != null) { /* 排空已经失效的引用通知。 */ }
    }

    override fun iterator(): MutableIterator<Any> = Collections.unmodifiableList(snapshot()).iterator()
}
