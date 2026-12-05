package kim.der.relaycn.rwgdx.graphics

import android.content.Context
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.corrodinggames.rts.zx.`R$drawable` as Drawable
import com.corrodinggames.rts.zx.gameFramework.k as GameEngine
import com.corrodinggames.rts.zx.gameFramework.m.*
import kim.der.relaycn.rwgdx.host.AndroidEngineRenderer
import java.io.InputStream
import java.util.IdentityHashMap
import java.util.concurrent.locks.Lock

/** Android fi 协议直接调用共享 libGDX 绘图核心，生命周期限定在 GL 线程。 */
class AndroidGameRenderer private constructor(
    private val target: AndroidGameImage?,
    private val root: AndroidGameRenderer?
) : AndroidEngineRenderer, fi {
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
    override val renderer: fi get() = this
    init { GameEngine.aV = true }
    override fun resize(width: Int, height: Int) = canvas.resize(width, height)
    override fun beginFrame() = canvas.beginFrame()
    override fun endFrame() {
        canvas.endFrame()
        // FrameBuffer 只自动恢复对象，不恢复内容；帧末同步使 resume 可恢复离屏缓存。
        if (root == null) images.forEach { it.snapshot() }
    }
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
    override fun a(value: e): fi = AndroidGameRenderer(wrapped(value), owner).also { owner.children.add(it) }
    override fun b(value: e): fi = a(value)
    override fun a(value: Context) { owner.context = value }
    override fun b() { owner.errorImage = a(Drawable.error_outmem) }
    override fun c(): l = frameCanvas
    override fun a(value: l?) {
        require(value == null || value === frameCanvas) { "Canvas belongs to another renderer" }
    }
    override fun a(value: a?) { mode = value }
    override fun a(id: Int): e = a(id, true)
    override fun a(id: Int, alpha: Boolean): e = checkNotNull(owner.context) {
        "Resource Context has not been configured"
    }.resources.openRawResource(id).use { a(it, alpha) }
    override fun a(stream: InputStream, alpha: Boolean): e = AndroidGameImage(GdxImage(stream.readBytes()), owner.images)
    override fun a(width: Int, height: Int, alpha: Boolean): e = AndroidGameImage(GdxImage(width, height), owner.images)
    override fun b(width: Int, height: Int, alpha: Boolean): e = a(width, height, alpha)
    override fun a(img: e, x: Float, y: Float, angle: Float, p: Paint?) {
        canvas.save()
        try { canvas.rotate(angle + 90f, x, y); a(img, x, y, p) } finally { canvas.restore() }
    }
    override fun a(img: e, src: Rect, x: Float, y: Float, angle: Float, p: Paint?) {
        canvas.save()
        try {
            canvas.rotate(angle + 90f, x, y)
            val halfWidth = (src.width() shr 1).toFloat(); val halfHeight = (src.height() shr 1).toFloat()
            a(img, src, RectF(x-halfWidth, y-halfHeight, x+halfWidth, y+halfHeight), p)
        } finally { canvas.restore() }
    }
    override fun a(img: e, src: Rect, dst: Rect, p: Paint?) = a(img, src, RectF(dst), p)
    override fun b(img: e, src: Rect, dst: Rect, p: Paint?) = a(img, src, dst, p)
    override fun a(img: e, src: Rect, dst: RectF, p: Paint?) {
        bind(img, p)
        canvas.drawImage(image(img), dst.left, dst.top, bitmapPaint(p), dst.width(), dst.height(), src.left, src.top, src.width(), src.height())
    }
    // Android Bitmap 绘制只取 Paint alpha；普通 Paint 的默认黑色不能把纹理染黑。
    private fun bitmapPaint(p: Paint?) = paint(p).copy(color = ((p?.alpha ?: 255) shl 24) or 0x00ffffff)
    override fun a(img: e, x: Float, y: Float, p: Paint?) = b(img, x-img.t, y-img.u, p)
    override fun a(img: e, x: Float, y: Float, p: Paint?, scale: Float) {
        canvas.save()
        try { a(scale, scale, x, y); b(img, x, y, p) } finally { canvas.restore() }
    }
    override fun b(img: e, x: Float, y: Float, p: Paint?) { bind(img, p); canvas.drawImage(image(img), x, y, bitmapPaint(p)) }
    override fun a(img: e, rect: Rect) = a(img, rect, null, 0, 0, 0, 0)
    override fun a(img: e, rect: Rect, p: Paint?, x: Int, y: Int, w: Int, h: Int) = fk.a(this, img, rect, p, x, y, w, h)
    override fun a(img: e, rect: RectF, p: Paint?, x: Float, y: Float) = fk.a(this, img, rect, p, x, y)
    override fun a(rect: Rect, p: Paint?) = a(RectF(rect), p)
    override fun b(rect: Rect, p: Paint?) = a(rect, p)
    override fun a(rect: RectF, p: Paint?) = canvas.drawRect(rect.left, rect.top, rect.width(), rect.height(), paint(p))
    override fun c(rect: Rect, p: Paint?) = canvas.drawRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), paint(p))
    override fun a(rect: Rect?) { if (rect == null) canvas.resetClip() else canvas.clipRect(rect.left.toFloat(), rect.top.toFloat(), rect.width().toFloat(), rect.height().toFloat()) }
    override fun a(rect: RectF?) { if (rect == null) canvas.resetClip() else canvas.clipRect(rect.left, rect.top, rect.width(), rect.height()) }
    override fun b(color: Int) = canvas.clear(color)
    override fun a(mode: PorterDuff.Mode) {
        require(mode == PorterDuff.Mode.CLEAR || mode == PorterDuff.Mode.SRC) { "Unsupported clear mode: $mode" }
        canvas.clear(0)
    }
    override fun a(text: String, x: Float, y: Float, p: Paint, background: Paint, padding: Float) {
        val width = canvas.measureText(text, paint(p))
        val shift = when (p.textAlign) { Paint.Align.CENTER -> width/2; Paint.Align.RIGHT -> width; else -> 0f }
        canvas.drawRect(x-shift-padding, y-padding, width+padding*2, p.textSize+padding*2, paint(background))
        a(text, x+padding/2, y+p.textSize-padding/2, p)
    }
    override fun a(text: String, x: Float, y: Float, p: Paint) = canvas.drawText(text, x, y, paint(p))
    override fun a(x: Float, y: Float, radius: Float, p: Paint?) = canvas.drawCircle(x, y, radius, paint(p))
    override fun b(x: Float, y: Float, radius: Float, p: Paint?) = a(x, y, radius, p)
    override fun a(points: FloatArray, count: Int, p: Paint?) = canvas.drawPoints(points, 0, count, paint(p))
    override fun a(x: Float, y: Float, x2: Float, y2: Float, p: Paint?) = canvas.drawLine(x, y, x2, y2, paint(p))
    override fun a(angle: Float, x: Float, y: Float) = canvas.rotate(angle, x, y)
    override fun a(x: Float, y: Float) = canvas.scale(x, y)
    override fun a(x: Float, y: Float, px: Float, py: Float) { canvas.translate(px, py); canvas.scale(x, y); canvas.translate(-px, -py) }
    override fun b(x: Float, y: Float) = canvas.translate(x, y)
    override fun g() = canvas.save()
    override fun h() = canvas.restore()
    override fun i() = canvas.save()
    override fun j() = canvas.restore()
    override fun a(callback: m) = callback.a(this)
    override fun k(): Int = canvas.width
    override fun l(): Int = canvas.height
    override fun a(width: Int, height: Int) = resize(width, height)
    override fun a(p: Paint): Int = p.textSize.toInt()
    override fun a(text: String, p: Paint): Int = canvas.measureText(text, paint(p)).toInt()
    override fun a(discard: Boolean) { if (discard) canvas.clear(0) else canvas.flush() }
    override fun d() = canvas.flush()
    override fun e() = canvas.flush()
    override fun f() = canvas.flush()
    override fun m() = canvas.clear(0)
    override fun n() = canvas.flush()
    override fun o(): e = checkNotNull(owner.errorImage) { "Renderer resources have not been initialized" }
    override fun p(): Unit = throw UnsupportedOperationException("Android fi.p() supplies no image or destination for export")
    override fun a(lock: Lock) = lock.lock()
    override fun b(lock: Lock) = lock.unlock()
    override fun a(shader: fo) { program(shader) }
    override fun close() {
        if (closed) return
        if (!owner.graphicsReleased) canvas.close()
        shaders.values.forEach(ShaderProgram::dispose); shaders.clear()
        if (root == null) { children.toList().forEach { it.close() }; children.clear(); images.toList().forEach { it.dispose() } }
        else owner.children.remove(this)
        closed = true
    }
}
