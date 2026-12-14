package kim.der.relaycn.rwforlwjglc.compat

/** 保留原版原生调用的运行时异常签名。 */
class NativeException : RuntimeException {
    /** 保留原生调用的错误描述。 */
    constructor(message: String) : super(message)
    /** 把原生错误码写入异常消息。 */
    constructor(error: Int) : super("Native error: $error")
}
