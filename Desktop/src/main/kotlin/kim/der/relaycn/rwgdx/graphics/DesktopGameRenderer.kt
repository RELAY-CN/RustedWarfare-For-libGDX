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

/** 桌面 y 协议的 libGDX 实现；由宿主在 GL 线程调用帧生命周期。 */
class DesktopGameRenderer private constructor(val canvas: GdxCanvas, private var context: Context?) : y, AutoCloseable {
    constructor(): this(GdxCanvas(), null)
    private val shaders = IdentityHashMap<ae, ShaderProgram>()
    private var commandCanvas: l? = null
    private var mode: a? = null
    private var errorImage: e? = null
    init { GameEngine.aY = true }
    fun resize(width: Int,height: Int) = canvas.resize(width,height)
    fun beginFrame() = canvas.beginFrame()
    fun endFrame() = canvas.endFrame()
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
    override fun a(value: e): y = DesktopGameRenderer(GdxCanvas(image(value)),context)
    override fun b(value: e): y = a(value)
    override fun a(): Boolean = false
    override fun a(value: Context) { context=value }
    override fun b() { errorImage = a(Drawable.error_general) }
    override fun d(): l? = commandCanvas
    override fun a(value: l?) { commandCanvas=value }
    override fun a(value: a?) { mode=value }
    override fun a(id: Int): e = a(id,true)
    override fun a(id: Int,alpha: Boolean): e {
        // 与原 PC java.e.b(int, boolean) 保持相同的资源 ID -> 文件路径映射。
        val path = checkNotNull(GameResources.f(id)) { "Unknown drawable resource: $id" }
        return File(path).inputStream().use { a(it,alpha) }
    }
    override fun a(stream: InputStream,alpha: Boolean): e = DesktopGameImage(GdxImage(stream.readBytes()))
    override fun a(width: Int,height: Int,alpha: Boolean): e = DesktopGameImage(GdxImage(width,height))
    override fun b(width: Int,height: Int,alpha: Boolean): e = a(width,height,alpha)
    override fun e() = canvas.flush()
    override fun a(img: e,x: Float,y: Float,angle: Float,p: Paint?) { bind(img,p); val i=image(img); canvas.drawImage(i,x-i.width/2f,y-i.height/2f,bitmapPaint(p),rotation=angle+90f) }
    override fun a(img: e,src: Rect,x: Float,y: Float,angle: Float,p: Paint?) { canvas.save(); canvas.rotate(angle,x,y); a(img,src,RectF(x-img.r,y-img.s,x+img.r,y+img.s),p); canvas.restore() }
    override fun a(img: e,src: Rect,dst: Rect,p: Paint?) = a(img,src,RectF(dst),p)
    override fun b(img: e,src: Rect,dst: Rect,p: Paint?) = a(img,src,dst,p)
    override fun a(img: e,src: Rect,dst: RectF,p: Paint?) { bind(img,p); canvas.drawImage(image(img),dst.a,dst.b,bitmapPaint(p),dst.c-dst.a,dst.d-dst.b,src.a,src.b,src.c-src.a,src.d-src.b) }
    override fun a(img: e,x: Float,y: Float,p: Paint?) = b(img,x-img.t,y-img.u,p)
    override fun a(img: e,x: Float,y: Float,p: Paint?,angle: Float,scale: Float) { canvas.save(); canvas.translate(x,y); canvas.scale(scale,scale); canvas.rotate(angle); b(img,0f,0f,p); canvas.restore() }
    override fun b(img: e,x: Float,y: Float,p: Paint?) { bind(img,p); canvas.drawImage(image(img),x,y,bitmapPaint(p)) }
    override fun a(rect: Rect,p: Paint?) = a(RectF(rect),p)
    override fun a(enabled: Boolean) { if(enabled) canvas.target?.readPixels() else canvas.flush() }
    override fun f() = canvas.flush()
    override fun a(img: e,rect: Rect,p: Paint?) = a(img,rect,p,0,0,0,0)
    override fun a(img: e,rect: Rect,p: Paint?,x: Int,y: Int,w: Int,h: Int) = aa.a(this,img,rect,p,x,y,w,h)
    override fun a(img: e,rect: RectF,p: Paint?,x: Float,y: Float,w: Int,h: Int) = aa.a(this,img,rect,p,x,y,w,h)
    override fun b(color: Int) = canvas.clear(color)
    override fun a(color: Int,mode: BlendMode) { canvas.clear(color); if(mode == BlendMode.CLEAR) canvas.clearAlpha() }
    override fun a(text: String,x: Float,y: Float,p: Paint,background: Paint,padding: Float) {
        val w=b(text,p).toFloat(); val h=a(text,p).toFloat(); val offset=when(p.j().ordinal) { 1 -> w/2; 2 -> w; else -> 0f }
        canvas.drawRect(x-offset-padding,y-h-padding,w+padding*2,h+padding*2,paint(background)); a(text,x,y,p)
    }
    override fun a(text: String,x: Float,y: Float,p: Paint) = canvas.drawText(text,x,y,paint(p))
    override fun b(rect: Rect,p: Paint?) = a(rect,p)
    override fun a(rect: RectF,p: Paint?) = canvas.drawRect(rect.a,rect.b,rect.c-rect.a,rect.d-rect.b,paint(p))
    override fun g() = canvas.flush()
    override fun h() = canvas.flush()
    override fun c(rect: Rect,p: Paint?) = canvas.drawRect(rect.a.toFloat(),rect.b.toFloat(),rect.c.toFloat(),rect.d.toFloat(),paint(p))
    override fun a(rect: Rect?) { if(rect == null) canvas.resetClip() else canvas.clipRect(rect.a.toFloat(),rect.b.toFloat(),(rect.c-rect.a).toFloat(),(rect.d-rect.b).toFloat()) }
    override fun a(rect: RectF?) { if(rect == null) canvas.resetClip() else canvas.clipRect(rect.a,rect.b,rect.c-rect.a,rect.d-rect.b) }
    override fun a(x: Float,y: Float,r: Float,p: Paint?) = canvas.drawCircle(x,y,r,paint(p))
    override fun b(x: Float,y: Float,r: Float,p: Paint?) = a(x,y,r,p)
    override fun a(points: FloatArray,offset: Int,count: Int,p: Paint?) = canvas.drawPoints(points,offset,count,paint(p))
    override fun i() = canvas.save()
    override fun j() = canvas.restore()
    override fun k() = canvas.save()
    override fun l() = canvas.restore()
    override fun a(angle: Float,x: Float,y: Float) = canvas.rotate(angle,x,y)
    override fun a(x: Float,y: Float) = canvas.scale(x,y)
    override fun a(x: Float,y: Float,px: Float,py: Float) { canvas.translate(px,py); canvas.scale(x,y); canvas.translate(-px,-py) }
    override fun b(x: Float,y: Float) = canvas.translate(x,y)
    override fun a(callback: m) = callback.a(this)
    override fun a(x: Float,y: Float,x2: Float,y2: Float,p: Paint?) = canvas.drawLine(x,y,x2,y2,paint(p))
    override fun m(): Int = canvas.width
    override fun n(): Int = canvas.height
    override fun a(width: Int,height: Int) = resize(width,height)
    override fun o() = canvas.clearAlpha()
    override fun a(p: Paint) { canvas.textHeight(paint(p)) }
    override fun p() = canvas.flush()
    override fun q() = close()
    override fun a(text: String,p: Paint): Int = canvas.textHeight(paint(p)).toInt()
    override fun b(text: String,p: Paint): Int = canvas.measureText(text,paint(p)).toInt()
    override fun r(): e = checkNotNull(errorImage) { "Renderer resources have not been initialized" }
    override fun a(img: e,file: File) = image(img).save(FileHandle(file))
    override fun a(lock: Lock) = lock.lock()
    override fun b(lock: Lock) = lock.unlock()
    override fun a(shader: ae) { program(shader) }
    override fun s(): Float = 1f
    override fun close() { canvas.close(); shaders.values.forEach { it.dispose() }; shaders.clear() }
}
