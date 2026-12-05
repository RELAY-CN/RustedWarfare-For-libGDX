package kim.der.relaycn.rwgdx.rmlui

/** JNI 只传值与资源句柄；原生端不持有引擎对象，所有调用限定在同一渲染线程。 */
object RmlNative {
    init {
        val path = System.getProperty("rw.rmlui.library")
        if (path == null) System.loadLibrary("rw_rmlui") else System.load(path)
    }
    @JvmStatic external fun create(callbacks: RmlCallbacks, font: ByteArray, width: Int, height: Int, density: Float): Long
    @JvmStatic external fun loadDocument(handle: Long, rml: String, resetInput: Boolean)
    @JvmStatic external fun render(handle: Long)
    @JvmStatic external fun resize(handle: Long, width: Int, height: Int, density: Float)
    @JvmStatic external fun pointerMove(handle: Long, x: Int, y: Int): Boolean
    @JvmStatic external fun pointerButton(handle: Long, button: Int, down: Boolean): Boolean
    @JvmStatic external fun scroll(handle: Long, x: Float, y: Float): Boolean
    @JvmStatic external fun key(handle: Long, keyCode: Int, down: Boolean): Boolean
    @JvmStatic external fun text(handle: Long, text: String): Boolean
    @JvmStatic external fun destroy(handle: Long)
}
