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

/** 左上原点、向下为正。不同离屏 Canvas 自动交接 framebuffer 和批次。 */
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
    var width: Int = target?.width ?: 1; private set
    var height: Int = target?.height ?: 1; private set

    fun resize(width: Int, height: Int) { require(width > 0 && height > 0); flush(); this.width = width; this.height = height }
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
    fun measureText(text: String, paint: GdxPaint = GdxPaint()): Float = GlyphLayout(font(paint), text).width
    fun textHeight(paint: GdxPaint = GdxPaint()): Float = font(paint).lineHeight
    fun beginFrame() { suspendActive(); transform.idt(); states.clear(); clip = null; activate() }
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
    fun flush() { if (drawing) batch.flush() }
    fun clear(argb: Int) {
        activate(); flush()
        val c = color(argb)
        Gdx.gl.glClearColor(c.r, c.g, c.b, c.a); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        target?.rendered = true
    }
    fun clearAlpha() {
        activate(); flush(); Gdx.gl.glColorMask(false, false, false, true)
        Gdx.gl.glClearColor(0f, 0f, 0f, 0f); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        Gdx.gl.glColorMask(true, true, true, true); target?.rendered = true
    }
    fun save() { states.push(Matrix4(transform) to clip?.let { Rectangle(it) }) }
    fun restore() { check(states.isNotEmpty()) { "Canvas state stack is empty" }; val s = states.pop(); transform.set(s.first); clip = s.second; changed(); if (active === this) applyClip() }
    private fun changed() { if (drawing) batch.transformMatrix = transform }
    fun translate(x: Float, y: Float) { transform.translate(x, y, 0f); changed() }
    fun scale(x: Float, y: Float) { transform.scale(x, y, 1f); changed() }
    fun rotate(degrees: Float, x: Float = 0f, y: Float = 0f) { transform.translate(x, y, 0f).rotate(0f, 0f, 1f, degrees).translate(-x, -y, 0f); changed() }
    fun clipRect(x: Float, y: Float, width: Float, height: Float) {
        val corners = arrayOf(Vector3(x,y,0f),Vector3(x+width,y,0f),Vector3(x,y+height,0f),Vector3(x+width,y+height,0f)).map { it.mul(transform) }
        clip = Rectangle(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x } - corners.minOf { it.x }, corners.maxOf { it.y } - corners.minOf { it.y })
        if (active === this) applyClip()
    }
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
    fun drawImage(image: GdxImage, x: Float, y: Float, paint: GdxPaint = GdxPaint(), width: Float = image.width.toFloat(), height: Float = image.height.toFloat(), srcX: Int = 0, srcY: Int = 0, srcWidth: Int = image.width, srcHeight: Int = image.height, rotation: Float = 0f) {
        require(image !== target) { "Cannot sample the active render target" }
        val tex = image.texture()
        prepare(paint)
        val filter = if (paint.filtered) com.badlogic.gdx.graphics.Texture.TextureFilter.Linear else com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest
        // 同一纹理改过滤参数前先提交旧批次，避免影响先前已排队的绘制。
        if (tex.minFilter != filter || tex.magFilter != filter) { flush(); tex.setFilter(filter, filter) }
        batch.draw(tex, x, y, width/2, height/2, width, height, 1f, 1f, rotation, srcX, if (image.framebuffer != null) image.height-srcY-srcHeight else srcY, srcWidth, srcHeight, false, image.framebuffer == null)
    }
    fun drawText(text: String, x: Float, baseline: Float, paint: GdxPaint = GdxPaint()) {
        val f = font(paint)
        val shift = when(paint.align) { GdxPaint.Align.LEFT -> 0f; GdxPaint.Align.CENTER -> measureText(text,paint)/2; GdxPaint.Align.RIGHT -> measureText(text,paint) }
        useShader(null); prepare(paint); f.color = color(paint.color)
        f.draw(batch, text, x-shift, baseline-f.lineHeight)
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
    fun drawRect(x: Float,y: Float,width: Float,height: Float,paint: GdxPaint = GdxPaint()) = shape(paint) { it.rect(x,y,width,height) }
    fun drawCircle(x: Float,y: Float,radius: Float,paint: GdxPaint = GdxPaint()) = shape(paint) { it.circle(x,y,radius, maxOf(20, kotlin.math.sqrt(radius.coerceAtLeast(0f)).toInt()*8)) }
    fun drawLine(x1: Float,y1: Float,x2: Float,y2: Float,paint: GdxPaint = GdxPaint()) = shape(paint.copy(style=GdxPaint.Style.FILL)) { it.rectLine(x1,y1,x2,y2,paint.strokeWidth.coerceAtLeast(1f)) }
    fun drawPoints(points: FloatArray, offset: Int, count: Int, paint: GdxPaint = GdxPaint()) {
        require(offset >= 0 && count >= 0 && offset+count <= points.size && count%2==0)
        shape(paint.copy(style=GdxPaint.Style.FILL)) { r -> for(i in offset until offset+count step 2) r.rect(points[i]-paint.strokeWidth/2,points[i+1]-paint.strokeWidth/2,paint.strokeWidth,paint.strokeWidth) }
    }
    override fun close() {
        if (closed) return
        endFrame()
        if (batchResource.isInitialized()) batch.dispose()
        if (shapesResource.isInitialized()) shapes.dispose()
        fonts.values.forEach { it.dispose() }; fonts.clear(); generator?.dispose(); generator = null
        closed = true
    }
    companion object {
        private var active: GdxCanvas? = null
        internal fun flushActive() { active?.flush() }
        internal fun suspendActive() {
            active?.let { if (it.drawing) { it.batch.end(); it.drawing=false }; it.target?.framebuffer?.end() }
            active = null
            Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
        }
        private fun color(argb: Int) = Color(((argb ushr 16) and 255)/255f,((argb ushr 8) and 255)/255f,(argb and 255)/255f,(argb ushr 24)/255f)
        /** 原版 fragment 使用 GLSL 130，但只依赖 ES 2.0 共有语法。 */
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
