package kim.der.relaycn.rwforlwjglc.compat

/** 可向新窗口提供共享 OpenGL 上下文的绘图目标。 */
interface Drawable {
    /** 返回供 GLFW 共享资源使用的窗口句柄。 */
    fun handle(): Long
}
