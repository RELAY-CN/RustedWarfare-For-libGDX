package kim.der.relaycn.rwforlwjglc.compat

/** 窗口、光标和音频初始化失败时供原版调用方捕获的受检异常。 */
class LWJGLException : Exception {
    /** 用兼容层检测到的失败原因构造异常。 */
    constructor(message: String) : super(message)
    /** 保留底层初始化异常的原因链。 */
    constructor(cause: Throwable) : super(cause)
}
