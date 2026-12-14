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

    /** 按登记顺序返回仍可访问的资源，快照在使用期间保持强引用。 */
    @Synchronized
    fun snapshot(): List<Any> {
        reap()
        return entries.mapNotNull { it.get() }
    }

    /** 追加一条弱引用，允许同一资源多次登记。 */
    @Synchronized
    override fun add(element: Any): Boolean {
        reap()
        entries.add(WeakReference(element, queue))
        return true
    }

    /** 当前快照中存活的条目数，包含重复登记。 */
    override val size: Int get() = snapshot().size

    /** 按对象身份移除全部匹配项，返回是否移除了至少一项。 */
    @Synchronized
    override fun remove(element: Any): Boolean {
        reap()
        return entries.removeIf { it.get() === element }
    }

    /** 清空登记与待处理的回收通知，资源自身由其所属方释放。 */
    @Synchronized
    override fun clear() {
        entries.clear()
        while (queue.poll() != null) { /* 排空已经失效的引用通知。 */ }
    }

    /** 遍历调用时的只读快照，迭代器不支持删除。 */
    override fun iterator(): MutableIterator<Any> = Collections.unmodifiableList(snapshot()).iterator()
}
