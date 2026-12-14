package kim.der.relaycn.rwgdx.rmlui

/** 顶点顺序 x,y,r,g,b,a,u,v，颜色与纹理采用预乘 Alpha，indices 为完整 32 位索引。 */
interface RmlCallbacks {
    /** 保存按三角形排列的索引和顶点，返回能用原生指针宽度表示的正句柄。 */
    fun compileGeometry(vertices: FloatArray, indices: IntArray): Long
    /** 将几何体按给定偏移绘制，纹理句柄为零时仅使用顶点颜色。 */
    fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long)
    /** 释放编译后的几何体，后续绘制不得再引用该句柄。 */
    fun releaseGeometry(handle: Long)
    /** 从已预乘 Alpha 的 RGBA8888 像素创建纹理，返回能用原生指针宽度表示的正句柄。 */
    fun generateTexture(rgba: ByteArray, width: Int, height: Int): Long
    /** 返回 texture id,width,height；找不到资源时应抛出带路径的异常。 */
    fun loadTexture(path: String): LongArray
    /** 释放由生成或加载回调返回的纹理句柄。 */
    fun releaseTexture(handle: Long)
    /** 启用或停用后续绘制的矩形裁剪。 */
    fun enableScissor(enabled: Boolean)
    /** 按 RmlUi 左上角坐标和逻辑尺寸更新裁剪矩形。 */
    fun setScissor(x: Int, y: Int, width: Int, height: Int)
    /** 设置按列排列的 4 × 4 变换矩阵，null 表示恢复单位矩阵。 */
    fun setTransform(matrix: FloatArray?)
    /** 读取原生文件接口请求的完整资源内容，供原生端在内存中定位和读取。 */
    fun readFile(path: String): ByteArray
    /** 接收内联事件动作。涉及原生会话的操作须排队到当前 JNI 调用返回后执行。 */
    fun onAction(id: String)
    /** 接收 RmlUi 原生日志级别和消息正文。 */
    fun log(level: Int, message: String)
    /** 在文本编辑焦点变化时请求显示或隐藏屏幕键盘。 */
    fun keyboard(visible: Boolean)
}
