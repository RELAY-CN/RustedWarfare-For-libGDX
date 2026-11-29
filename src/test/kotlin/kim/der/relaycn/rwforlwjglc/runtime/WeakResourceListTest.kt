package kim.der.relaycn.rwforlwjglc.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.lang.ref.WeakReference

class WeakResourceListTest {
    @Test
    fun hotReloadSnapshotStaysValidWhenRegistrationsChange() {
        val list = WeakResourceList()
        val first = Any()
        val second = Any()
        list.add(first)
        list.add(second)
        val scan = list.iterator()
        list.remove(first)
        list.add(Any())
        assertSame(first, scan.next())
        assertSame(second, scan.next())
        assertFalse(scan.hasNext())
    }

    @Test
    fun registryDoesNotKeepUnusedResourcesAlive() {
        val list = WeakResourceList()
        val tracked = addUnreferencedResource(list)
        val timeout = System.nanoTime() + 3_000_000_000L
        while (tracked.get() != null && System.nanoTime() < timeout) {
            System.gc()
            Thread.sleep(20)
        }
        assertNull(tracked.get(), "Hot reload registry retained an unused resource")
        assertEquals(0, list.size)
    }

    private fun addUnreferencedResource(list: WeakResourceList): WeakReference<Any> {
        val value = ByteArray(1024 * 1024)
        list.add(value)
        return WeakReference(value)
    }
}
