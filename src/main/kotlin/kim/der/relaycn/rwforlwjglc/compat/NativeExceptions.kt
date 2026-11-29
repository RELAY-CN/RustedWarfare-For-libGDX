package kim.der.relaycn.rwforlwjglc.compat

class LWJGLException : Exception {
    constructor(message: String) : super(message)
    constructor(cause: Throwable) : super(cause)
}

class NativeException : RuntimeException {
    constructor(message: String) : super(message)
    constructor(error: Int) : super("Native error: $error")
}
