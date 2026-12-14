package kim.der.relaycn.rwforlwjglc.compat

import java.util.concurrent.locks.LockSupport

/** 以休眠代替 Thread.yield 忙等，保持游戏自己的模拟时间步。 */
class FramePacer {
    private var deadline = 0L
    private var previousFps = 0

    /** 等待当前帧的剩余时间。非正帧率重置计时，中断会提前结束等待并保留中断标记。 */
    fun sync(fps: Int) {
        var remaining = delayNanos(fps, System.nanoTime())
        while (remaining > 0) {
            LockSupport.parkNanos(remaining)
            if (Thread.currentThread().isInterrupted) {
                previousFps = 0
                return
            }
            remaining = deadline - System.nanoTime()
        }
    }

    internal fun delayNanos(fps: Int, now: Long): Long {
        if (fps <= 0) {
            previousFps = 0
            return 0L
        }
        val interval = 1_000_000_000L / fps
        val next = (if (fps == previousFps) deadline else now) + interval
        previousFps = fps
        val remaining = next - now
        // 切页或 VSync 已耗尽本帧预算，下帧从现在计时。
        deadline = if (remaining > 0) next else now
        return remaining.coerceAtLeast(0)
    }
}
