package kim.der.relaycn.rwgdx.rmlui

/** 顶点顺序 x,y,r,g,b,a,u,v，颜色与纹理采用预乘 Alpha，indices 为完整 32 位索引。 */
interface RmlCallbacks {
    fun compileGeometry(vertices: FloatArray, indices: IntArray): Long
    fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long)
    fun releaseGeometry(handle: Long)
    fun generateTexture(rgba: ByteArray, width: Int, height: Int): Long
    /** 返回 texture id,width,height；找不到资源时应抛出带路径的异常。 */
    fun loadTexture(path: String): LongArray
    fun releaseTexture(handle: Long)
    fun enableScissor(enabled: Boolean)
    fun setScissor(x: Int, y: Int, width: Int, height: Int)
    fun setTransform(matrix: FloatArray?)
    fun readFile(path: String): ByteArray
    fun onAction(id: String)
    fun log(level: Int, message: String)
    fun keyboard(visible: Boolean)
}
