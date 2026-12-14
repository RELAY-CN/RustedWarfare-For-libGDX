package kim.der.relaycn.rwgdx.graphics

import android.content.Context
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.corrodinggames.rts.`R$drawable` as Drawable
import com.corrodinggames.rts.gameFramework.k as GameEngine
import com.corrodinggames.rts.gameFramework.m.*
import kim.der.relaycn.rwgdx.host.AndroidEngineRenderer
import java.io.InputStream
import java.util.IdentityHashMap
import java.util.concurrent.locks.Lock

/** Android fi 协议直接调用共享 libGDX 绘图核心，生命周期限定在 GL 线程。 */
class AndroidGameRenderer private constructor(
    private val target: AndroidGameImage?,
    private val root: AndroidGameRenderer?
) : AndroidEngineRenderer, fi {
    /** 创建管理窗口、子画布和图像注册表的根渲染器。 */
    constructor() : this(null, null)
    private var canvas = GdxCanvas(target?.image)
    private val owner: AndroidGameRenderer get() = root ?: this
    private val images = mutableSetOf<AndroidGameImage>()
    private val children = mutableListOf<AndroidGameRenderer>()
    private val shaders = IdentityHashMap<fo, ShaderProgram>()
    private var context: Context? = null
    private val frameCanvas = AndroidFrameCanvas(this)
    private var mode: a? = null
    private var errorImage: e? = null
    private var closed = false
    private var graphicsReleased = false
    /** 供宿主提交给引擎的 fi 接口，直接指向当前实例。 */
    override val renderer: fi get() = this
    init { GameEngine.aV = true }
    /** 提交当前批次，设置逻辑画布的正数宽高。 */
    override fun resize(width: Int, height: Int) = canvas.resize(width, height)
    /** 开始一帧并重置变换、裁剪和状态栈。 */
    override fun beginFrame() = canvas.beginFrame()
    /** 结束当前画布的绘制。根渲染器同时读回已修改的离屏图像，供上下文恢复使用。 */
    override fun endFrame() {
        canvas.endFrame()
        // FrameBuffer 只自动恢复对象，不恢复内容；帧末同步使 resume 可恢复离屏缓存。
        if (root == null) images.forEach { it.snapshot() }
    }
    /** 由根渲染器从 CPU 快照重建图像和各画布，沿用原来的逻辑尺寸。 */
    override fun resume() {
        check(root == null) { "Only the root renderer owns context restoration" }
        val renderers = listOf(this) + children
        val dimensions = renderers.map { it.canvas.width to it.canvas.height }
        if (!graphicsReleased) renderers.forEach { it.canvas.close(); it.shaders.values.forEach(ShaderProgram::dispose); it.shaders.clear() }
        images.forEach { it.restoreContext() }
        renderers.forEachIndexed { index, renderer ->
            renderer.canvas = GdxCanvas(renderer.target?.image)
            renderer.canvas.resize(dimensions[index].first, dimensions[index].second)
        }
        graphicsReleased = false
    }
    /** 由根渲染器提交像素修改并释放所有画布、程序及图像的 GPU 资源，保留恢复所需的像素。 */
    override fun releaseGraphics() {
        check(root == null)
        if (graphicsReleased) return
        (listOf(this) + children).forEach { it.canvas.close(); it.shaders.values.forEach(ShaderProgram::dispose); it.shaders.clear() }
        images.forEach { it.commitPixels(); it.image.releaseGraphics() }
        graphicsReleased = true
    }
    private fun wrapped(value: e): AndroidGameImage = value as? AndroidGameImage
        ?: error("Unsupported Android image: ${value.javaClass.name}")
    private fun image(value: e): GdxImage = wrapped(value).image
    private fun paint(value: Paint?): GdxPaint = if (value == null) GdxPaint() else GdxPaint(
        color = value.color, strokeWidth = value.strokeWidth,
        style = GdxPaint.Style.entries[value.style.ordinal], textSize = value.textSize,
        align = GdxPaint.Align.entries[value.textAlign.ordinal], filtered = value.isFilterBitmap
    )
    private fun program(shader: fo): ShaderProgram {
        if (shader.k) { shaders.remove(shader)?.dispose(); shader.k = false }
        return shaders.getOrPut(shader) { GdxCanvas.compileShader(shader.e, shader.f) }
    }
    private fun bind(value: e, paint: Paint?) {
        val shader = (paint as? fq)?.c ?: value.n()
        if (shader == null) { canvas.useShader(null); return }
        shader.a(paint, value)
        canvas.useShader(program(shader)) { program ->
            var unit = 1
            for (uniform in shader.n) {
                if (!program.hasUniform(uniform.a)) continue
                val texture = uniform.f
                if (texture != null) {
                    val source = image(texture)
                    if (uniform.g) program.setUniformf(uniform.a, source.width.toFloat(), source.height.toFloat())
                    else { source.texture().bind(unit); program.setUniformi(uniform.a, unit++) }
                } else when (uniform.e.size) {
                    1 -> program.setUniformf(uniform.a, uniform.e[0])
                    2 -> program.setUniformf(uniform.a, uniform.e[0], uniform.e[1])
                    4 -> program.setUniformf(uniform.a, uniform.e[0], uniform.e[1], uniform.e[2], uniform.e[3])
                    else -> error("Unsupported uniform size: ${uniform.a}")
                }
                uniform.c = false
            }
        }
    }
    /** 为指定 Android 图像创建离屏渲染器，并注册到根渲染器参与上下文恢复。 */
    override fun a(value: e): fi = AndroidGameRenderer(wrapped(value), owner).also { owner.children.add(it) }
    /** 与另一离屏入口相同，创建指向指定图像的新渲染器。 */
    override fun b(value: e): fi = a(value)
    /** 设置根渲染器及所有子画布共用的 Android 资源上下文。 */
    override fun a(value: Context) { owner.context = value }
    /** 加载内存不足时使用的占位图，保存到根渲染器。 */
    override fun b() { owner.errorImage = a(Drawable.error_outmem) }
    /** 取得绑定到当前渲染器的帧画布。 */
    override fun c(): l = frameCanvas
    /**
     * 校验画布归属，传 null 时保留现有画布。
     *
     * @throws IllegalArgumentException 画布属于其他渲染器
     */
    override fun a(value: l?) {
        require(value == null || value === frameCanvas) { "Canvas belongs to another renderer" }
    }
    /** 保存引擎传入的可空绘制模式。 */
    override fun a(value: a?) { mode = value }
    /** 使用共享的 Android 资源上下文按编号解码图像。 */
    override fun a(id: Int): e = a(id, true)
    /**
     * 从原始资源加载图像并关闭资源流。
     *
     * @throws IllegalStateException 根渲染器尚未设置资源上下文
     */
    override fun a(id: Int, alpha: Boolean): e = checkNotNull(owner.context) {
        "Resource Context has not been configured"
    }.resources.openRawResource(id).use { a(it, alpha) }
    /** 读取流的剩余内容并解码，流由调用方关闭。透明通道取决于源图像，忽略 alpha 标志。 */
    override fun a(stream: InputStream, alpha: Boolean): e = AndroidGameImage(GdxImage(stream.readBytes()), owner.images)
    /** 按像素宽高创建空白 RGBA 图像，alpha 标志不改变存储格式。 */
    override fun a(width: Int, height: Int, alpha: Boolean): e = AndroidGameImage(GdxImage(width, height), owner.images)
    /** 创建在根渲染器中登记的空白 RGBA 图像。 */
    override fun b(width: Int, height: Int, alpha: Boolean): e = a(width, height, alpha)
    /** 以给定坐标为整图中心，按引擎角度加 90 度旋转。 */
    override fun a(img: e, x: Float, y: Float, angle: Float, p: Paint?) {
        canvas.save()
        try { canvas.rotate(angle + 90f, x, y); a(img, x, y, p) } finally { canvas.restore() }
    }
    /** 按源矩形宽高的一半向下取整定位目标边界，绕给定中心旋转 angle 加 90 度。 */
    override fun a(img: e, src: Rect, x: Float, y: Float, angle: Float, p: Paint?) {
        canvas.save()
        try {
            canvas.rotate(angle + 90f, x, y)
            val halfWidth = (src.width() shr 1).toFloat(); val halfHeight = (src.height() shr 1).toFloat()
            a(img, src, RectF(x-halfWidth, y-halfHeight, x+halfWidth, y+halfHeight), p)
        } finally { canvas.restore() }
    }
    /** 将源像素区域缩放到整数边界指定的目标矩形。 */
    override fun a(img: e, src: Rect, dst: Rect, p: Paint?) = a(img, src, RectF(dst), p)
    /** 按整数源、目标矩形绘制，与同参数的 `a` 使用相同的缩放规则。 */
    override fun b(img: e, src: Rect, dst: Rect, p: Paint?) = a(img, src, dst, p)
    /** 将源像素区域映射到浮点目标矩形，优先使用画笔指定的着色器。 */
    override fun a(img: e, src: Rect, dst: RectF, p: Paint?) {
        bind(img, p)
        canvas.drawImage(image(img), dst.left, dst.top, bitmapPaint(p), dst.width(), dst.height(), src.left, src.top, src.width(), src.height())
    }
    // Android Bitmap 绘制只取 Paint alpha；普通 Paint 的默认黑色不能把纹理染黑。
    private fun bitmapPaint(p: Paint?) = paint(p).copy(color = ((p?.alpha ?: 255) shl 24) or 0x00ffffff)
    /** 以给定坐标为中心，按图像缓存的半宽和半高定位整图。 */
    override fun a(img: e, x: Float, y: Float, p: Paint?) = b(img, x-img.t, y-img.u, p)
    /** 以给定左上角为固定点等比缩放并绘制整图。 */
    override fun a(img: e, x: Float, y: Float, p: Paint?, scale: Float) {
        canvas.save()
        try { a(scale, scale, x, y); b(img, x, y, p) } finally { canvas.restore() }
    }
    /** 从给定左上角按原尺寸绘制，画笔颜色只提供透明度。 */
    override fun b(img: e, x: Float, y: Float, p: Paint?) { bind(img, p); canvas.drawImage(image(img), x, y, bitmapPaint(p)) }
    /** 以默认画笔和零偏移在整数矩形中平铺图像。 */
    override fun a(img: e, rect: Rect) = a(img, rect, null, 0, 0, 0, 0)
    /** 将整数范围、平铺偏移和步长调整参数交给原版平铺算法。 */
    override fun a(img: e, rect: Rect, p: Paint?, x: Int, y: Int, w: Int, h: Int) = fk.a(this, img, rect, p, x, y, w, h)
    /** 在浮点矩形内按指定偏移平铺，边缘由原版算法裁切。 */
    override fun a(img: e, rect: RectF, p: Paint?, x: Float, y: Float) = fk.a(this, img, rect, p, x, y)
    /** 按整数矩形的左右和上下边界计算宽高并绘制。 */
    override fun a(rect: Rect, p: Paint?) = a(RectF(rect), p)
    /** 按整数矩形边界绘制填充或描边。 */
    override fun b(rect: Rect, p: Paint?) = a(rect, p)
    /** 使用浮点矩形的边界差作为绘制宽高。 */
    override fun a(rect: RectF, p: Paint?) = canvas.drawRect(rect.left, rect.top, rect.width(), rect.height(), paint(p))
    /** 将矩形后两个字段直接用作宽高，前两个字段作为左上角坐标。 */
    override fun c(rect: Rect, p: Paint?) = canvas.drawRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), paint(p))
    /** 按当前变换设置整数矩形裁剪，传 null 取消裁剪。 */
    override fun a(rect: Rect?) { if (rect == null) canvas.resetClip() else canvas.clipRect(rect.left.toFloat(), rect.top.toFloat(), rect.width().toFloat(), rect.height().toFloat()) }
    /** 按当前变换设置浮点矩形裁剪，传 null 取消裁剪。 */
    override fun a(rect: RectF?) { if (rect == null) canvas.resetClip() else canvas.clipRect(rect.left, rect.top, rect.width(), rect.height()) }
    /** 用指定 ARGB 颜色清空当前绘制区域。 */
    override fun b(color: Int) = canvas.clear(color)
    /**
     * 将当前绘制区域清为透明黑。
     *
     * @throws IllegalArgumentException 模式为 CLEAR 和 SRC 以外的值
     */
    override fun a(mode: PorterDuff.Mode) {
        require(mode == PorterDuff.Mode.CLEAR || mode == PorterDuff.Mode.SRC) { "Unsupported clear mode: $mode" }
        canvas.clear(0)
    }
    /** 按文字宽度和字号绘制带内边距的背景，以 y 为文字区域顶边并按半个内边距调整基线。 */
    override fun a(text: String, x: Float, y: Float, p: Paint, background: Paint, padding: Float) {
        val width = canvas.measureText(text, paint(p))
        val shift = when (p.textAlign) { Paint.Align.CENTER -> width/2; Paint.Align.RIGHT -> width; else -> 0f }
        canvas.drawRect(x-shift-padding, y-padding, width+padding*2, p.textSize+padding*2, paint(background))
        a(text, x+padding/2, y+p.textSize-padding/2, p)
    }
    /** 按画笔的字号、颜色和对齐方式绘制文字，y 表示基线。 */
    override fun a(text: String, x: Float, y: Float, p: Paint) = canvas.drawText(text, x, y, paint(p))
    /** 按圆心和半径绘制圆，填充和描边取决于画笔样式。 */
    override fun a(x: Float, y: Float, radius: Float, p: Paint?) = canvas.drawCircle(x, y, radius, paint(p))
    /** 使用与同参数 `a` 一致的圆形绘制规则。 */
    override fun b(x: Float, y: Float, radius: Float, p: Paint?) = a(x, y, radius, p)
    /** 从数组开头按横纵坐标对绘点，count 为坐标分量数且须为偶数。 */
    override fun a(points: FloatArray, count: Int, p: Paint?) = canvas.drawPoints(points, 0, count, paint(p))
    /** 绘制连接两端点的线段，线宽至少为一个逻辑单位。 */
    override fun a(x: Float, y: Float, x2: Float, y2: Float, p: Paint?) = canvas.drawLine(x, y, x2, y2, paint(p))
    /** 绕给定枢轴旋转当前坐标系，角度单位为度。 */
    override fun a(angle: Float, x: Float, y: Float) = canvas.rotate(angle, x, y)
    /** 相对当前原点分别缩放横轴和纵轴。 */
    override fun a(x: Float, y: Float) = canvas.scale(x, y)
    /** 以 (px, py) 为固定点分别缩放横轴和纵轴。 */
    override fun a(x: Float, y: Float, px: Float, py: Float) { canvas.translate(px, py); canvas.scale(x, y); canvas.translate(-px, -py) }
    /** 按给定横纵偏移平移当前坐标系。 */
    override fun b(x: Float, y: Float) = canvas.translate(x, y)
    /** 将变换和裁剪压栈，供 `h()` 恢复。 */
    override fun g() = canvas.save()
    /** 弹出最近保存的变换和裁剪，栈为空时抛出异常。 */
    override fun h() = canvas.restore()
    /** 在同一画布状态栈中保存变换和裁剪，供 `j()` 恢复。 */
    override fun i() = canvas.save()
    /** 恢复最近一次保存的画布状态，要求状态栈非空。 */
    override fun j() = canvas.restore()
    /** 同步调用引擎绘图回调，并传入当前渲染器。 */
    override fun a(callback: m) = callback.a(this)
    /** 返回当前画布的逻辑宽度。 */
    override fun k(): Int = canvas.width
    /** 返回当前画布的逻辑高度。 */
    override fun l(): Int = canvas.height
    /** 从引擎协议更新画布的逻辑尺寸，宽高必须为正。 */
    override fun a(width: Int, height: Int) = resize(width, height)
    /** 返回画笔字号截去小数后的值，用于 Android 协议的文字高度查询。 */
    override fun a(p: Paint): Int = p.textSize.toInt()
    /** 测量文字的排版宽度，截去小数部分。 */
    override fun a(text: String, p: Paint): Int = canvas.measureText(text, paint(p)).toInt()
    /** discard 为 true 时清为透明黑，否则仅提交当前批次。 */
    override fun a(discard: Boolean) { if (discard) canvas.clear(0) else canvas.flush() }
    /** 提交画布中待绘制的精灵批次。 */
    override fun d() = canvas.flush()
    /** 提交当前画布的待绘制内容，保留帧状态。 */
    override fun e() = canvas.flush()
    /** 提交当前精灵批次，保留变换和裁剪。 */
    override fun f() = canvas.flush()
    /** 将当前绘制区域的颜色和透明度全部清零。 */
    override fun m() = canvas.clear(0)
    /** 提交当前画布的绘制批次，不释放资源。 */
    override fun n() = canvas.flush()
    /**
     * 取得根渲染器加载的内存不足占位图。
     *
     * @throws IllegalStateException 渲染资源尚未初始化
     */
    override fun o(): e = checkNotNull(owner.errorImage) { "Renderer resources have not been initialized" }
    /**
     * Android 协议的无参导出入口缺少源图像和目的地。
     *
     * @throws UnsupportedOperationException 每次调用均抛出
     */
    override fun p(): Unit = throw UnsupportedOperationException("Android fi.p() supplies no image or destination for export")
    /** 获取调用方提供的锁，须与解锁入口配对使用。 */
    override fun a(lock: Lock) = lock.lock()
    /** 释放当前线程持有的指定锁。 */
    override fun b(lock: Lock) = lock.unlock()
    /** 按着色器对象缓存编译结果，收到重编译标记时先释放旧程序。 */
    override fun a(shader: fo) { program(shader) }
    /** 关闭本画布和程序并解除注册。根渲染器还会关闭子画布和所有登记的图像，可重复调用。 */
    override fun close() {
        if (closed) return
        if (!owner.graphicsReleased) canvas.close()
        shaders.values.forEach(ShaderProgram::dispose); shaders.clear()
        if (root == null) { children.toList().forEach { it.close() }; children.clear(); images.toList().forEach { it.dispose() } }
        else owner.children.remove(this)
        closed = true
    }
}
