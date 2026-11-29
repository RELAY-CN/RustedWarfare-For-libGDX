package kim.der.relaycn.rwforlwjglc.compat

import java.util.concurrent.locks.LockSupport

/** 以休眠代替 Thread.yield 忙等，保持游戏自己的模拟时间步。 */
class FramePacer {
    private var deadline = 0L
    private var previousFps = 0

    fun sync(fps: Int) {
        if (fps <= 0) {
            deadline = 0
            return
        }
        val interval = 1_000_000_000L / fps
        val now = System.nanoTime()
        if (fps != previousFps || deadline == 0L || now - deadline > interval * 4) {
            deadline = now
        }
        previousFps = fps
        deadline += interval
        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) {
                return
            }
            LockSupport.parkNanos(remaining)
            if (Thread.currentThread().isInterrupted) {
                deadline = 0
                return
            }
        }
    }
}
