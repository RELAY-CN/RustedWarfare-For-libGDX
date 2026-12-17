package kim.der.relaycn.rwgdx.graphics

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Rectangle
import com.badlogic.gdx.math.Vector3
import java.util.ArrayDeque

/** 左上原点、向下为正。不同离屏 Canvas 自动交接 framebuffer 和批次。
 *
 * 同一渲染线程共享当前激活画布，所有绘制和释放操作必须在有效 GL 上下文中串行调用。
 *
 * @property target 借用的离屏图像；null 绘制到窗口，关闭画布不会关闭该图像
 */
class GdxCanvas(val target: GdxImage? = null) : AutoCloseable {
    private val batchResource = lazy { SpriteBatch() }
    private val shapesResource = lazy { ShapeRenderer() }
    private val batch by batchResource
    private val shapes by shapesResource
    private val transform = Matrix4()
    private val states = ArrayDeque<Pair<Matrix4, Rectangle?>>()
    private var clip: Rectangle? = null
    private var drawing = false
    private var closed = false
    private val fonts = mutableMapOf<Int, BitmapFont>()
    private var generator: FreeTypeFontGenerator? = null
    /** 当前逻辑画布宽度。 */
    var width: Int = target?.width ?: 1; private set
    /** 当前逻辑画布高度。 */
    var height: Int = target?.height ?: 1; private set

    /** 调整逻辑画布尺寸；调整前提交当前绘制批次。 */
    fun resize(width: Int, height: Int) { require(width > 0 && height > 0); flush(); this.width = width; this.height = height }
    /** 替换字体文件并清理旧字体缓存。 */
    fun configureFont(file: FileHandle) {
        flush(); fonts.values.forEach { it.dispose() }; fonts.clear(); generator?.dispose()
        generator = FreeTypeFontGenerator(file)
    }
    private fun font(paint: GdxPaint): BitmapFont = fonts.getOrPut(paint.textSize.toInt().coerceAtLeast(1)) {
        val source = generator ?: FreeTypeFontGenerator(GameFonts.resolve()).also { generator = it }
        source.generateFont(FreeTypeFontGenerator.FreeTypeFontParameter().apply {
            size = paint.textSize.toInt().coerceAtLeast(1); flip = true; incremental = true
        })
    }
    /** 返回指定文本按当前字体绘制时的宽度。 */
    fun measureText(text: String, paint: GdxPaint = GdxPaint()): Float = GlyphLayout(font(paint), text).width
    /** 返回当前字体的行高。 */
    fun textHeight(paint: GdxPaint = GdxPaint()): Float = font(paint).lineHeight
    /**
     * 结束上一画布批次，重置本画布的变换、状态栈和裁剪，再激活目标。
     */
    fun beginFrame() { suspendActive(); transform.idt(); states.clear(); clip = null; activate() }
    /**
     * 本画布为当前激活目标时结束批次并退出 framebuffer；不释放画布资源。
     */
    fun endFrame() { if (active === this) suspendActive() }
    private fun activate() {
        check(!closed) { "Canvas is closed" }
        if (active === this) return
        suspendActive()
        target?.target()?.begin() ?: Gdx.gl.glViewport(0, 0, Gdx.graphics.backBufferWidth, Gdx.graphics.backBufferHeight)
        batch.projectionMatrix = Matrix4().setToOrtho2D(0f, height.toFloat(), width.toFloat(), -height.toFloat())
        batch.transformMatrix = transform
        batch.begin(); drawing = true; active = this; applyClip()
    }
    /** 提交当前 SpriteBatch 中已排队的绘制。 */
    fun flush() { if (drawing) batch.flush() }
    /** 使用 ARGB 颜色清空当前画布。 */
    fun clear(argb: Int) {
        activate(); flush()
        val c = color(argb)
        Gdx.gl.glClearColor(c.r, c.g, c.b, c.a); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        target?.rendered = true
    }
    /** 仅清空当前画布的 alpha 通道。 */
    fun clearAlpha() {
        activate(); flush(); Gdx.gl.glColorMask(false, false, false, true)
        Gdx.gl.glClearColor(0f, 0f, 0f, 0f); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        Gdx.gl.glColorMask(true, true, true, true); target?.rendered = true
    }
    /**
     * 复制当前变换和裁剪区域入栈，供 restore 成对恢复。
     */
    fun save() { states.push(Matrix4(transform) to clip?.let { Rectangle(it) }) }
    /**
     * 恢复最近一次保存的变换和裁剪，并更新当前批次状态。
     *
     * @throws IllegalStateException 状态栈为空
     */
    fun restore() { check(states.isNotEmpty()) { "Canvas state stack is empty" }; val s = states.pop(); transform.set(s.first); clip = s.second; changed(); if (active === this) applyClip() }
    private fun changed() { if (drawing) batch.transformMatrix = transform }
    /** 平移当前变换矩阵。 */
    fun translate(x: Float, y: Float) { transform.translate(x, y, 0f); changed() }
    /** 缩放当前变换矩阵。 */
    fun scale(x: Float, y: Float) { transform.scale(x, y, 1f); changed() }
    /** 绕指定枢轴旋转当前变换矩阵。 */
    fun rotate(degrees: Float, x: Float = 0f, y: Float = 0f) { transform.translate(x, y, 0f).rotate(0f, 0f, 1f, degrees).translate(-x, -y, 0f); changed() }
    /** 按当前变换设置矩形裁剪区域。 */
    fun clipRect(x: Float, y: Float, width: Float, height: Float) {
        val corners = arrayOf(Vector3(x,y,0f),Vector3(x+width,y,0f),Vector3(x,y+height,0f),Vector3(x+width,y+height,0f)).map { it.mul(transform) }
        clip = Rectangle(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x } - corners.minOf { it.x }, corners.maxOf { it.y } - corners.minOf { it.y })
        if (active === this) applyClip()
    }
    /** 关闭当前画布的矩形裁剪。 */
    fun resetClip() { clip = null; if (active === this) applyClip() }
    private fun applyClip() {
        flush(); val r = clip
        if (r == null) Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST) else {
            val sx = if (target == null) Gdx.graphics.backBufferWidth.toFloat()/width else 1f
            val sy = if (target == null) Gdx.graphics.backBufferHeight.toFloat()/height else 1f
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST)
            Gdx.gl.glScissor((r.x*sx).toInt(), ((height-r.y-r.height)*sy).toInt(), (r.width*sx).toInt().coerceAtLeast(0), (r.height*sy).toInt().coerceAtLeast(0))
        }
    }
    /**
     * 切换图片批次使用的程序；设置 uniform 前先提交旧批次。
     *
     * @param shader 借用的程序，null 恢复 SpriteBatch 默认程序
     * @param uniforms 非空程序绑定后执行的赋值动作；动作正常返回后恢复活动纹理单元为 0
     */
    fun useShader(shader: ShaderProgram?, uniforms: ((ShaderProgram) -> Unit)? = null) {
        activate()
        // SpriteBatch 在程序切换时自行提交；普通图片复用默认程序，保留批量绘制。
        batch.shader = shader
        if (shader != null && uniforms != null) {
            batch.flush(); shader.bind(); uniforms(shader); Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        }
    }
    private fun prepare(paint: GdxPaint) {
        activate(); batch.color = color(paint.color)
        batch.setBlendFunctionSeparate(GL20.GL_SRC_ALPHA, if (paint.additive) GL20.GL_ONE else GL20.GL_ONE_MINUS_SRC_ALPHA, GL20.GL_SRC_ALPHA, if (target != null || paint.additive) GL20.GL_ONE else GL20.GL_ONE_MINUS_SRC_ALPHA)
        target?.rendered = true
    }
    /**
     * 绘制图像区域，自动处理 framebuffer 纹理的纵向方向。
     *
     * 修改同一纹理的过滤方式前提交已有批次，保证之前排队的绘制保持原过滤方式。
     *
     * @param image 借用的源图像，不能等于当前离屏 target
     * @param x 目标左上角横坐标
     * @param y 目标左上角纵坐标
     * @param paint 色彩、混合与过滤设置
     * @param width 目标宽度
     * @param height 目标高度
     * @param srcX 源区域横坐标，像素
     * @param srcY 源区域纵坐标，像素
     * @param srcWidth 源区域宽度，像素
     * @param srcHeight 源区域高度，像素
     * @param rotation 绕目标矩形中心旋转的角度，度
     * @throws IllegalArgumentException 试图采样当前渲染目标
     */
    fun drawImage(image: GdxImage, x: Float, y: Float, paint: GdxPaint = GdxPaint(), width: Float = image.width.toFloat(), height: Float = image.height.toFloat(), srcX: Int = 0, srcY: Int = 0, srcWidth: Int = image.width, srcHeight: Int = image.height, rotation: Float = 0f) {
        require(image !== target) { "Cannot sample the active render target" }
        val tex = image.texture()
        prepare(paint)
        val filter = if (paint.filtered) com.badlogic.gdx.graphics.Texture.TextureFilter.Linear else com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest
        // 同一纹理改过滤参数前先提交旧批次，避免影响先前已排队的绘制。
        if (tex.minFilter != filter || tex.magFilter != filter) { flush(); tex.setFilter(filter, filter) }
        batch.draw(tex, x, y, width/2, height/2, width, height, 1f, 1f, rotation, srcX, if (image.framebuffer != null) image.height-srcY-srcHeight else srcY, srcWidth, srcHeight, false, image.framebuffer == null)
    }
    /** 按基线和对齐方式绘制文本。 */
    fun drawText(text: String, x: Float, baseline: Float, paint: GdxPaint = GdxPaint()) {
        val f = font(paint)
        val shift = when(paint.align) { GdxPaint.Align.LEFT -> 0f; GdxPaint.Align.CENTER -> measureText(text,paint)/2; GdxPaint.Align.RIGHT -> measureText(text,paint) }
        useShader(null); prepare(paint); f.color = color(paint.color)
        // flip 字体从大写字形顶部起绘，行距还包含升降部留白，不能用于换算基线。
        f.draw(batch, text, x - shift, baseline - f.capHeight)
    }
    private fun shape(paint: GdxPaint, action: (ShapeRenderer) -> Unit) {
        // ShapeRenderer 使用独立程序，后续普通批次不能继续继承图片 shader。
        useShader(null); prepare(paint); batch.end(); drawing = false
        shapes.projectionMatrix = batch.projectionMatrix; shapes.transformMatrix = transform; shapes.color = color(paint.color)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFuncSeparate(GL20.GL_SRC_ALPHA, if(paint.additive) GL20.GL_ONE else GL20.GL_ONE_MINUS_SRC_ALPHA, GL20.GL_SRC_ALPHA, if(target != null) GL20.GL_ONE else GL20.GL_ONE_MINUS_SRC_ALPHA)
        Gdx.gl.glLineWidth(paint.strokeWidth.coerceAtLeast(1f))
        try {
            if (paint.style != GdxPaint.Style.STROKE) {
                shapes.begin(ShapeRenderer.ShapeType.Filled)
                try { action(shapes) } finally { shapes.end() }
            }
            if (paint.style != GdxPaint.Style.FILL) {
                shapes.begin(ShapeRenderer.ShapeType.Line)
                try { action(shapes) } finally { shapes.end() }
            }
        } finally { batch.begin(); drawing = true }
    }
    /** 绘制矩形。 */
    fun drawRect(x: Float,y: Float,width: Float,height: Float,paint: GdxPaint = GdxPaint()) = shape(paint) { it.rect(x,y,width,height) }
    /** 绘制圆形。 */
    fun drawCircle(x: Float,y: Float,radius: Float,paint: GdxPaint = GdxPaint()) = shape(paint) { it.circle(x,y,radius, maxOf(20, kotlin.math.sqrt(radius.coerceAtLeast(0f)).toInt()*8)) }
    /** 绘制线段。 */
    fun drawLine(x1: Float,y1: Float,x2: Float,y2: Float,paint: GdxPaint = GdxPaint()) = shape(paint.copy(style=GdxPaint.Style.FILL)) { it.rectLine(x1,y1,x2,y2,paint.strokeWidth.coerceAtLeast(1f)) }
    /** 按偶数个坐标绘制点。 */
    fun drawPoints(points: FloatArray, offset: Int, count: Int, paint: GdxPaint = GdxPaint()) {
        require(offset >= 0 && count >= 0 && offset+count <= points.size && count%2==0)
        shape(paint.copy(style=GdxPaint.Style.FILL)) { r -> for(i in offset until offset+count step 2) r.rect(points[i]-paint.strokeWidth/2,points[i+1]-paint.strokeWidth/2,paint.strokeWidth,paint.strokeWidth) }
    }
    /**
     * 释放画布拥有的批次、形状和字体缓存；不释放借用的 target，重复关闭无操作。
     */
    override fun close() {
        if (closed) return
        endFrame()
        if (batchResource.isInitialized()) batch.dispose()
        if (shapesResource.isInitialized()) shapes.dispose()
        fonts.values.forEach { it.dispose() }; fonts.clear(); generator?.dispose(); generator = null
        closed = true
    }
    /** 协调当前活动画布的批次切换，提供跨平台着色器编译入口。 */
    companion object {
        private var active: GdxCanvas? = null
        internal fun flushActive() { active?.flush() }
        internal fun suspendActive() {
            active?.let { if (it.drawing) { it.batch.end(); it.drawing=false }; it.target?.framebuffer?.end() }
            active = null
            Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
        }
        private fun color(argb: Int) = Color(((argb ushr 16) and 255)/255f,((argb ushr 8) and 255)/255f,(argb and 255)/255f,(argb ushr 24)/255f)
        /**
         * 将原版 GLSL 130 的共有语法适配为当前 SpriteBatch 使用的着色器。
         *
         * 固定管线顶点程序替换为显式属性版本；编译失败先释放新程序，再传播日志异常。
         *
         * @param vertex 原始顶点源码
         * @param fragment 原始片元源码
         * @return 已编译的程序，由调用方 dispose
         * @throws IllegalStateException 着色器编译失败
         */
        fun compileShader(vertex: String, fragment: String): ShaderProgram {
            val converted = fragment.replace(Regex("(?m)^\\s*#version\\s+130\\s*$"), "")
                .replace(Regex("(?m)^\\s*precision\\s+(?:lowp|mediump|highp)\\s+float\\s*;\\s*$"), "")
            // 原 PC 顶点程序依赖固定管线；SpriteBatch 只提供显式属性与 u_projTrans。
            val batchVertex = if (vertex.contains("gl_Vertex") || vertex.contains("gl_ProjectionMatrix")) """
                attribute vec4 a_position;
                attribute vec4 a_color;
                attribute vec2 a_texCoord0;
                uniform mat4 u_projTrans;
                varying vec4 v_color;
                varying vec2 v_texCoords;
                void main() {
                    v_color = a_color;
                    v_color.a *= 255.0 / 254.0;
                    v_texCoords = a_texCoord0;
                    gl_Position = u_projTrans * a_position;
                }
            """.trimIndent() else vertex.replace(Regex("(?m)^\\s*#version\\s+130\\s*$"), "")
            val shader = ShaderProgram(batchVertex, "#ifdef GL_ES\nprecision mediump float;\n#endif\n"+converted)
            if (!shader.isCompiled) { val log = shader.log; shader.dispose(); error(log) }
            return shader
        }
    }
}
