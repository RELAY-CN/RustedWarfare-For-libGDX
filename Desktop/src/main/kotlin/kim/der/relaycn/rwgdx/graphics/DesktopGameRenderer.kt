package kim.der.relaycn.rwgdx.graphics

import android.content.Context
import android.graphics.Paint
import android.graphics.LightingColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.PorterDuff.Mode as BlendMode
import com.corrodinggames.rts.`R$drawable` as Drawable
import com.corrodinggames.rts.gameFramework.l as GameEngine
import com.corrodinggames.rts.gameFramework.f as GameResources
import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.corrodinggames.rts.gameFramework.m.*
import java.io.File
import java.io.InputStream
import java.util.IdentityHashMap
import java.util.concurrent.locks.Lock

/**
 * 桌面 y 协议的 libGDX 实现；由宿主在 GL 线程调用帧生命周期。
 *
 * @property canvas 渲染器管理的画布，关闭渲染器时一并释放。
 */
class DesktopGameRenderer private constructor(val canvas: GdxCanvas, private var context: Context?) : y, AutoCloseable {
    /** 创建绘制到窗口的渲染器，初始状态未关联资源上下文。 */
    constructor(): this(GdxCanvas(), null)
    private val shaders = IdentityHashMap<ae, ShaderProgram>()
    private var commandCanvas: l? = null
    private var mode: a? = null
    private var errorImage: e? = null
    init { GameEngine.aY = true }
    /** 提交当前批次，设置逻辑画布的正数宽高。 */
    fun resize(width: Int,height: Int) = canvas.resize(width,height)
    /** 开始一帧并重置变换、裁剪和状态栈。 */
    fun beginFrame() = canvas.beginFrame()
    /** 当前画布处于活动状态时提交批次并退出绘制目标。 */
    fun endFrame() = canvas.endFrame()
    /** 改用指定字体文件并释放此前缓存的各字号字形。 */
    fun configureFont(file: FileHandle) = canvas.configureFont(file)
    private fun image(value: e): GdxImage = (value.c() as? DesktopGameImage ?: error("Unsupported image: ${value.javaClass.name}")).image
    private fun paint(value: Paint?): GdxPaint = if(value == null) GdxPaint() else GdxPaint(
        color=value.e(), strokeWidth=value.g(), style=GdxPaint.Style.entries[value.d().ordinal],
        textSize=value.k(), align=GdxPaint.Align.entries[value.j().ordinal], filtered=value.c())
    private fun bitmapPaint(value: Paint?): GdxPaint {
        val result = paint(value)
        // Bitmap 默认只受 Paint alpha 影响；LightingColorFilter 才提供 RGB 染色。
        result.color = (result.color and -0x1000000) or 0x00ffffff
        val filter = value?.h() as? LightingColorFilter
        if (filter != null && filter.a != 0 && filter.a != -1) {
            val original = value.e()
            fun channel(shift: Int) = (((original ushr shift) and 255) * ((filter.a ushr shift) and 255) / 255) shl shift
            result.color = channel(24) or channel(16) or channel(8) or channel(0)
            result.additive = true
        }
        return result
    }
    private fun program(shader: ae): ShaderProgram {
        if(shader.m) { shaders.remove(shader)?.dispose(); shader.m=false }
        return shaders.getOrPut(shader) { GdxCanvas.compileShader(shader.e,shader.f) }
    }
    private fun bind(value: e, paint: Paint?) {
        val shader = (paint as? ag)?.q() ?: value.B()
        if(shader == null) { canvas.useShader(null); return }
        shader.a(paint,value)
        canvas.useShader(program(shader)) { p ->
            var unit=1
            for(uniform in shader.p) {
                if(!p.hasUniform(uniform.a)) continue
                val tex=uniform.f
                if(tex != null) {
                    val source=image(tex)
                    if(uniform.g) p.setUniformf(uniform.a,source.width.toFloat(),source.height.toFloat())
                    else { source.texture().bind(unit); p.setUniformi(uniform.a,unit++) }
                } else when(uniform.e.size) {
                    1 -> p.setUniformf(uniform.a,uniform.e[0])
                    2 -> p.setUniformf(uniform.a,uniform.e[0],uniform.e[1])
                    4 -> p.setUniformf(uniform.a,uniform.e[0],uniform.e[1],uniform.e[2],uniform.e[3])
                    else -> error("Unsupported uniform size: ${uniform.a}")
                }
                uniform.c=false
            }
        }
    }
    /** 创建借用指定图像作为离屏目标的独立渲染器，沿用当前资源上下文。 */
    override fun a(value: e): y = DesktopGameRenderer(GdxCanvas(image(value)),context)
    /** 与另一离屏入口相同，创建指向指定图像的新渲染器。 */
    override fun b(value: e): y = a(value)
    /** 桌面后端对此协议查询固定返回 false。 */
    override fun a(): Boolean = false
    /** 保存提供给后续离屏渲染器的资源上下文。 */
    override fun a(value: Context) { context=value }
    /** 加载通用错误占位图，供资源初始化后通过 `r()` 取得。 */
    override fun b() { errorImage = a(Drawable.error_general) }
    /** 返回引擎设置的命令画布，未设置时为 null。 */
    override fun d(): l? = commandCanvas
    /** 记录借用的命令画布，传 null 可解除关联。 */
    override fun a(value: l?) { commandCanvas=value }
    /** 保存引擎传入的可空绘制模式。 */
    override fun a(value: a?) { mode=value }
    /** 按桌面 drawable 资源编号加载图像，默认请求保留透明度。 */
    override fun a(id: Int): e = a(id,true)
    /**
     * 将资源编号映射到桌面文件，解码后关闭文件流。
     *
     * @throws IllegalStateException 无法解析资源编号
     */
    override fun a(id: Int,alpha: Boolean): e {
        // 与原 PC java.e.b(int, boolean) 保持相同的资源 ID -> 文件路径映射。
        val path = checkNotNull(GameResources.f(id)) { "Unknown drawable resource: $id" }
        return File(path).inputStream().use { a(it,alpha) }
    }
    /** 读取流的剩余内容并解码，流由调用方关闭。透明通道取决于源图像，忽略 alpha 标志。 */
    override fun a(stream: InputStream,alpha: Boolean): e = DesktopGameImage(GdxImage(stream.readBytes()))
    /** 按像素宽高创建空白 RGBA 图像，alpha 标志不改变存储格式。 */
    override fun a(width: Int,height: Int,alpha: Boolean): e = DesktopGameImage(GdxImage(width,height))
    /** 按指定尺寸分配空白图像，沿用 RGBA 存储格式。 */
    override fun b(width: Int,height: Int,alpha: Boolean): e = a(width,height,alpha)
    /** 提交画布中待绘制的精灵批次。 */
    override fun e() = canvas.flush()
    /** 以给定坐标为整图中心，按引擎角度加 90 度旋转。 */
    override fun a(img: e,x: Float,y: Float,angle: Float,p: Paint?) { bind(img,p); val i=image(img); canvas.drawImage(i,x-i.width/2f,y-i.height/2f,bitmapPaint(p),rotation=angle+90f) }
    /** 将源区域缩放到以整图半宽和半高确定的目标矩形，围绕给定中心旋转 angle 度。 */
    override fun a(img: e,src: Rect,x: Float,y: Float,angle: Float,p: Paint?) { canvas.save(); canvas.rotate(angle,x,y); a(img,src,RectF(x-img.r,y-img.s,x+img.r,y+img.s),p); canvas.restore() }
    /** 将源像素区域缩放到整数边界指定的目标矩形。 */
    override fun a(img: e,src: Rect,dst: Rect,p: Paint?) = a(img,src,RectF(dst),p)
    /** 按整数源、目标矩形绘制，与同参数的 `a` 使用相同的缩放规则。 */
    override fun b(img: e,src: Rect,dst: Rect,p: Paint?) = a(img,src,dst,p)
    /** 将源像素区域映射到浮点目标矩形，优先使用画笔指定的着色器。 */
    override fun a(img: e,src: Rect,dst: RectF,p: Paint?) { bind(img,p); canvas.drawImage(image(img),dst.a,dst.b,bitmapPaint(p),dst.c-dst.a,dst.d-dst.b,src.a,src.b,src.c-src.a,src.d-src.b) }
    /** 以给定坐标为中心，按图像缓存的半宽和半高定位整图。 */
    override fun a(img: e,x: Float,y: Float,p: Paint?) = b(img,x-img.t,y-img.u,p)
    /** 以给定左上角为枢轴等比缩放并旋转整图，角度单位为度。 */
    override fun a(img: e,x: Float,y: Float,p: Paint?,angle: Float,scale: Float) { canvas.save(); canvas.translate(x,y); canvas.scale(scale,scale); canvas.rotate(angle); b(img,0f,0f,p); canvas.restore() }
    /** 从给定左上角按原尺寸绘制，应用透明度和可选的光照滤色。 */
    override fun b(img: e,x: Float,y: Float,p: Paint?) { bind(img,p); canvas.drawImage(image(img),x,y,bitmapPaint(p)) }
    /** 按整数矩形的左右和上下边界计算宽高并绘制。 */
    override fun a(rect: Rect,p: Paint?) = a(RectF(rect),p)
    /** 启用时将离屏目标的绘制结果读回 CPU，关闭时提交当前批次。 */
    override fun a(enabled: Boolean) { if(enabled) canvas.target?.readPixels() else canvas.flush() }
    /** 提交当前画布的待绘制内容，保留帧状态。 */
    override fun f() = canvas.flush()
    /** 从零偏移开始在整数矩形内平铺图像。 */
    override fun a(img: e,rect: Rect,p: Paint?) = a(img,rect,p,0,0,0,0)
    /** 将整数范围、平铺偏移和步长调整参数交给原版平铺算法。 */
    override fun a(img: e,rect: Rect,p: Paint?,x: Int,y: Int,w: Int,h: Int) = aa.a(this,img,rect,p,x,y,w,h)
    /** 在浮点矩形内按指定偏移平铺，边缘由原版算法裁切。 */
    override fun a(img: e,rect: RectF,p: Paint?,x: Float,y: Float,w: Int,h: Int) = aa.a(this,img,rect,p,x,y,w,h)
    /** 用指定 ARGB 颜色清空当前绘制区域。 */
    override fun b(color: Int) = canvas.clear(color)
    /** 先按指定颜色清屏，CLEAR 模式再将 alpha 通道清零。 */
    override fun a(color: Int,mode: BlendMode) { canvas.clear(color); if(mode == BlendMode.CLEAR) canvas.clearAlpha() }
    /** 按文字对齐方式和字体行高绘制带内边距的背景，再以 y 为基线绘制文字。 */
    override fun a(text: String,x: Float,y: Float,p: Paint,background: Paint,padding: Float) {
        val w=b(text,p).toFloat(); val h=a(text,p).toFloat(); val offset=when(p.j().ordinal) { 1 -> w/2; 2 -> w; else -> 0f }
        canvas.drawRect(x-offset-padding,y-h-padding,w+padding*2,h+padding*2,paint(background)); a(text,x,y,p)
    }
    /** 按画笔的字号、颜色和对齐方式绘制文字，y 表示基线。 */
    override fun a(text: String,x: Float,y: Float,p: Paint) = canvas.drawText(text,x,y,paint(p))
    /** 按整数矩形边界绘制填充或描边。 */
    override fun b(rect: Rect,p: Paint?) = a(rect,p)
    /** 使用浮点矩形的边界差作为绘制宽高。 */
    override fun a(rect: RectF,p: Paint?) = canvas.drawRect(rect.a,rect.b,rect.c-rect.a,rect.d-rect.b,paint(p))
    /** 提交当前精灵批次，保留变换和裁剪。 */
    override fun g() = canvas.flush()
    /** 提交排队的绘制命令，保持当前画布可用。 */
    override fun h() = canvas.flush()
    /** 将矩形后两个字段直接用作宽高，前两个字段作为左上角坐标。 */
    override fun c(rect: Rect,p: Paint?) = canvas.drawRect(rect.a.toFloat(),rect.b.toFloat(),rect.c.toFloat(),rect.d.toFloat(),paint(p))
    /** 按当前变换设置整数矩形裁剪，传 null 取消裁剪。 */
    override fun a(rect: Rect?) { if(rect == null) canvas.resetClip() else canvas.clipRect(rect.a.toFloat(),rect.b.toFloat(),(rect.c-rect.a).toFloat(),(rect.d-rect.b).toFloat()) }
    /** 按当前变换设置浮点矩形裁剪，传 null 取消裁剪。 */
    override fun a(rect: RectF?) { if(rect == null) canvas.resetClip() else canvas.clipRect(rect.a,rect.b,rect.c-rect.a,rect.d-rect.b) }
    /** 按圆心和半径绘制圆，填充和描边取决于画笔样式。 */
    override fun a(x: Float,y: Float,r: Float,p: Paint?) = canvas.drawCircle(x,y,r,paint(p))
    /** 使用与同参数 `a` 一致的圆形绘制规则。 */
    override fun b(x: Float,y: Float,r: Float,p: Paint?) = a(x,y,r,p)
    /** 从 offset 开始按横纵坐标对绘点，count 为坐标分量数且须为偶数。 */
    override fun a(points: FloatArray,offset: Int,count: Int,p: Paint?) = canvas.drawPoints(points,offset,count,paint(p))
    /** 将变换和裁剪压栈，供 `j()` 恢复。 */
    override fun i() = canvas.save()
    /** 弹出最近保存的变换和裁剪，栈为空时抛出异常。 */
    override fun j() = canvas.restore()
    /** 在同一画布状态栈中保存变换和裁剪，供 `l()` 恢复。 */
    override fun k() = canvas.save()
    /** 恢复最近一次保存的画布状态，要求状态栈非空。 */
    override fun l() = canvas.restore()
    /** 绕给定枢轴旋转当前坐标系，角度单位为度。 */
    override fun a(angle: Float,x: Float,y: Float) = canvas.rotate(angle,x,y)
    /** 相对当前原点分别缩放横轴和纵轴。 */
    override fun a(x: Float,y: Float) = canvas.scale(x,y)
    /** 以 (px, py) 为固定点分别缩放横轴和纵轴。 */
    override fun a(x: Float,y: Float,px: Float,py: Float) { canvas.translate(px,py); canvas.scale(x,y); canvas.translate(-px,-py) }
    /** 按给定横纵偏移平移当前坐标系。 */
    override fun b(x: Float,y: Float) = canvas.translate(x,y)
    /** 同步调用引擎绘图回调，并传入当前渲染器。 */
    override fun a(callback: m) = callback.a(this)
    /** 绘制连接两端点的线段，线宽至少为一个逻辑单位。 */
    override fun a(x: Float,y: Float,x2: Float,y2: Float,p: Paint?) = canvas.drawLine(x,y,x2,y2,paint(p))
    /** 返回当前画布的逻辑宽度。 */
    override fun m(): Int = canvas.width
    /** 返回当前画布的逻辑高度。 */
    override fun n(): Int = canvas.height
    /** 从引擎协议更新画布的逻辑尺寸，宽高必须为正。 */
    override fun a(width: Int,height: Int) = resize(width,height)
    /** 将当前绘制区域的 alpha 通道清零，保留 RGB 分量。 */
    override fun o() = canvas.clearAlpha()
    /** 按画笔字号预先加载字体并缓存行高所需的字体对象。 */
    override fun a(p: Paint) { canvas.textHeight(paint(p)) }
    /** 提交当前画布的绘制批次，不释放资源。 */
    override fun p() = canvas.flush()
    /** 通过引擎生命周期入口关闭画布和着色器。 */
    override fun q() = close()
    /** 返回当前字体的整数行高，与传入字符串的内容无关。 */
    override fun a(text: String,p: Paint): Int = canvas.textHeight(paint(p)).toInt()
    /** 测量文字的排版宽度，截去小数部分。 */
    override fun b(text: String,p: Paint): Int = canvas.measureText(text,paint(p)).toInt()
    /**
     * 取得通用错误占位图。
     *
     * @throws IllegalStateException 渲染资源尚未初始化
     */
    override fun r(): e = checkNotNull(errorImage) { "Renderer resources have not been initialized" }
    /** 将图像的最新像素以 PNG 格式保存到指定文件。 */
    override fun a(img: e,file: File) = image(img).save(FileHandle(file))
    /** 获取调用方提供的锁，须与解锁入口配对使用。 */
    override fun a(lock: Lock) = lock.lock()
    /** 释放当前线程持有的指定锁。 */
    override fun b(lock: Lock) = lock.unlock()
    /** 按着色器对象缓存编译结果，收到重编译标记时先释放旧程序。 */
    override fun a(shader: ae) { program(shader) }
    /** 返回桌面渲染协议使用的固定缩放系数 1。 */
    override fun s(): Float = 1f
    /** 释放画布和缓存的着色器程序，离屏目标图像仍由调用方持有。 */
    override fun close() { canvas.close(); shaders.values.forEach { it.dispose() }; shaders.clear() }
}
