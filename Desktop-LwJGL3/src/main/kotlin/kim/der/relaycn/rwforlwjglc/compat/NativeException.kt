package kim.der.relaycn.rwforlwjglc.compat

class NativeException : RuntimeException {
    constructor(message: String) : super(message)
    constructor(error: Int) : super("Native error: $error")
}
