package kim.der.relaycn.rwgdx.rmlui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes.Usage
import com.badlogic.gdx.graphics.glutils.PixmapTextureData
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.BufferUtils
import kim.der.relaycn.rwgdx.graphics.GameFonts
import kotlin.math.ceil
import kotlin.math.floor

/** 资源句柄不暴露 GL id；所有回调与资源生命周期均由渲染线程串行执行。 */
class RmlRenderer(private val resourceReader: ((String) -> ByteArray)? = null, private val action: (String) -> Unit) : RmlCallbacks, AutoCloseable {
    private data class Image(val pixels: Pixmap, val texture: Texture)
    private val geometry = linkedMapOf<Long, List<Mesh>>()
    private val images = linkedMapOf<Long, Image>()
    private var sequence = 1L
    private var closed = false
    /** 当前渲染线程的文档句柄，创建前和关闭后为零。 */
    var handle = 0L
        private set
    private var width = 1
    private var height = 1
    private val projection = Matrix4()
    private val transform = Matrix4()
    private val translated = Matrix4()
    private val shader = ShaderProgram(
        """attribute vec2 a_position;
            attribute vec4 a_color;
            attribute vec2 a_texCoord0;
            uniform mat4 u_projection;
            uniform mat4 u_transform;
            varying vec4 v_color;
            varying vec2 v_uv;
            void main() { v_color=a_color; v_uv=a_texCoord0;
              gl_Position=u_projection*u_transform*vec4(a_position,0.0,1.0); }
        """.trimIndent(),
        """#ifdef GL_ES
            precision mediump float;
            #endif
            varying vec4 v_color;
            varying vec2 v_uv;
            uniform sampler2D u_texture;
            void main() { gl_FragColor=v_color*texture2D(u_texture,v_uv); }
        """.trimIndent()
    )
    private var scissor = false
    private var scissorRect = intArrayOf(0, 0, 0, 0)
    private var oldViewport = IntArray(4)
    private var oldScissor = IntArray(4)
    private var oldBlend = IntArray(4)
    private var oldEnabled = BooleanArray(4)
    private var oldActiveTexture = GL20.GL_TEXTURE0
    private var oldTexture = 0
    private var oldProgram = 0
    private val white: Long

    init {
        check(shader.isCompiled) { "RmlUi shader compilation failed: ${shader.log}" }
        white = generateTexture(byteArrayOf(-1, -1, -1, -1), 1, 1)
    }

    /** 为当前 Surface 创建原生文档上下文。首次尺寸通知可能晚于挂接。 */
    fun createContext(width: Int, height: Int, density: Float) {
        check(!closed && handle == 0L)
        resize(width.coerceAtLeast(1), height.coerceAtLeast(1))
        handle = RmlNative.create(this, GameFonts.resolve().readBytes(), this.width, this.height, density)
    }

    /** 绘制文档并在回调失败时恢复游戏 GL 状态。 */
    fun draw() {
        check(handle != 0L)
        begin()
        try {
            RmlNative.render(handle)
        } finally {
            end()
        }
    }

    /** 按正的逻辑宽高重建左上角为原点的正交投影。 */
    fun resize(width: Int, height: Int) {
        require(width > 0 && height > 0)
        this.width = width; this.height = height
        // RmlUi 与输入均以左上为原点；DPI 仅在 framebuffer 裁剪时换算一次。
        projection.setToOrtho(0f, width.toFloat(), height.toFloat(), 0f, -1f, 1f)
    }

    private fun ints(parameter: Int, count: Int): IntArray {
        val buffer = BufferUtils.newIntBuffer(count)
        Gdx.gl.glGetIntegerv(parameter, buffer)
        return IntArray(count) { buffer.get(it) }
    }

    /** 保存宿主的视口、裁剪、混合、纹理与程序状态，初始化预乘 Alpha 绘制。须与 [end] 配对且不嵌套。 */
    fun begin() {
        check(!closed)
        oldViewport = ints(GL20.GL_VIEWPORT, 4)
        oldScissor = ints(GL20.GL_SCISSOR_BOX, 4)
        oldBlend = intArrayOf(ints(GL20.GL_BLEND_SRC_RGB, 1)[0], ints(GL20.GL_BLEND_DST_RGB, 1)[0],
            ints(GL20.GL_BLEND_SRC_ALPHA, 1)[0], ints(GL20.GL_BLEND_DST_ALPHA, 1)[0])
        oldEnabled = booleanArrayOf(Gdx.gl.glIsEnabled(GL20.GL_BLEND), Gdx.gl.glIsEnabled(GL20.GL_DEPTH_TEST),
            Gdx.gl.glIsEnabled(GL20.GL_CULL_FACE), Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST))
        oldActiveTexture = ints(GL20.GL_ACTIVE_TEXTURE, 1)[0]
        oldProgram = ints(GL20.GL_CURRENT_PROGRAM, 1)[0]
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        oldTexture = ints(GL20.GL_TEXTURE_BINDING_2D, 1)[0]
        Gdx.gl.glViewport(0, 0, Gdx.graphics.backBufferWidth, Gdx.graphics.backBufferHeight)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA)
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
        scissor = false
        transform.idt()
    }

    /** 恢复 [begin] 保存的宿主绘图状态，原生渲染抛出异常时也应调用。 */
    fun end() {
        val flags = intArrayOf(GL20.GL_BLEND, GL20.GL_DEPTH_TEST, GL20.GL_CULL_FACE, GL20.GL_SCISSOR_TEST)
        flags.forEachIndexed { i, flag -> if (oldEnabled[i]) Gdx.gl.glEnable(flag) else Gdx.gl.glDisable(flag) }
        Gdx.gl.glBlendFuncSeparate(oldBlend[0], oldBlend[1], oldBlend[2], oldBlend[3])
        Gdx.gl.glScissor(oldScissor[0], oldScissor[1], oldScissor[2], oldScissor[3])
        Gdx.gl.glViewport(oldViewport[0], oldViewport[1], oldViewport[2], oldViewport[3])
        Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, oldTexture)
        Gdx.gl.glActiveTexture(oldActiveTexture)
        Gdx.gl.glUseProgram(oldProgram)
    }

    /**
     * 按完整三角形拆分网格并为每批重排索引，返回该组网格的句柄。
     *
     * @throws IllegalArgumentException 顶点或三角形数据不完整、含非有限值或索引越界
     */
    override fun compileGeometry(vertices: FloatArray, indices: IntArray): Long {
        check(!closed)
        require(vertices.size % 8 == 0 && indices.size % 3 == 0) { "RmlUi geometry must contain 8-float vertices and triangles" }
        require(vertices.all { it.isFinite() }) { "Non-finite RmlUi vertex" }
        val count = vertices.size / 8
        require(indices.all { it >= 0 && it < count }) { "RmlUi index outside vertex buffer ($count vertices)" }
        val batches = mutableListOf<Mesh>()
        val remap = HashMap<Int, Int>()
        val localVertices = FloatArray(MAX_VERTICES * 8)
        val localIndices = ShortArray(MAX_INDICES)
        var usedIndices = 0
        fun flush() {
            if (usedIndices == 0) return
            val mesh = Mesh(true, remap.size, usedIndices,
                VertexAttribute(Usage.Position, 2, "a_position"),
                VertexAttribute(Usage.ColorUnpacked, 4, "a_color"),
                VertexAttribute(Usage.TextureCoordinates, 2, "a_texCoord0"))
            try {
                mesh.setVertices(localVertices, 0, remap.size * 8)
                mesh.setIndices(localIndices, 0, usedIndices)
                batches.add(mesh)
            } catch (failure: Throwable) { mesh.dispose(); throw failure }
            remap.clear(); usedIndices = 0
        }
        try {
            for (triangle in indices.indices step 3) {
                // 以完整三角形拆批并重新编号，绝不直接将 32 位原始索引截成 Short。
                val extra = (0..2).map { indices[triangle + it] }.distinct().count { !remap.containsKey(it) }
                if (remap.size + extra > MAX_VERTICES || usedIndices + 3 > MAX_INDICES) flush()
                repeat(3) { offset ->
                    val original = indices[triangle + offset]
                    val local = remap.getOrPut(original) {
                        val next = remap.size
                        vertices.copyInto(localVertices, next * 8, original * 8, original * 8 + 8)
                        next
                    }
                    localIndices[usedIndices++] = local.toShort()
                }
            }
            flush()
        } catch (failure: Throwable) { batches.forEach { it.dispose() }; throw failure }
        val id = sequence++
        geometry[id] = batches
        return id
    }

    /** 在当前变换下平移并绘制全部网格。纹理句柄为零时使用白色像素保留顶点颜色。 */
    override fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long) {
        val meshes = checkNotNull(geometry[handle]) { "Unknown RmlUi geometry $handle" }
        val image = checkNotNull(images[if (texture == 0L) white else texture]) { "Unknown RmlUi texture $texture" }
        shader.bind()
        shader.setUniformMatrix("u_projection", projection)
        translated.set(transform).translate(x, y, 0f)
        shader.setUniformMatrix("u_transform", translated)
        shader.setUniformi("u_texture", 0)
        image.texture.bind(0)
        meshes.forEach { it.render(shader, GL20.GL_TRIANGLES) }
    }

    /** 移除句柄并释放对应的全部网格，未知或已释放的句柄会触发异常。 */
    override fun releaseGeometry(handle: Long) {
        checkNotNull(geometry.remove(handle)) { "Unknown RmlUi geometry $handle" }.forEach { it.dispose() }
    }

    /** 直接上传预乘 RGBA 像素，要求正宽高且每像素恰好四字节。 */
    override fun generateTexture(rgba: ByteArray, width: Int, height: Int): Long {
        require(width > 0 && height > 0 && width.toLong() * height * 4 == rgba.size.toLong()) { "Invalid RmlUi RGBA texture: ${width}x$height/${rgba.size}" }
        val pixels = Pixmap(width, height, Pixmap.Format.RGBA8888)
        pixels.pixels.put(rgba).flip()
        // RmlUi 生成纹理已是预乘颜色；文件解码纹理在 loadTexture 中单独预乘。
        return store(pixels)
    }

    private fun store(pixels: Pixmap, wrap: Texture.TextureWrap = Texture.TextureWrap.ClampToEdge): Long {
        try {
            val texture = Texture(PixmapTextureData(pixels, Pixmap.Format.RGBA8888, false, false, true))
            texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
            texture.setWrap(wrap, wrap)
            val id = sequence++
            images[id] = Image(pixels, texture)
            return id
        } catch (failure: Throwable) { pixels.dispose(); throw failure }
    }

    /** 解码资源并按 Alpha 预乘颜色，依次返回纹理句柄、像素宽度和高度。 */
    override fun loadTexture(path: String): LongArray {
        val bytes = readFile(path)
        val pixels = try { Pixmap(bytes, 0, bytes.size) } catch (failure: Exception) {
            throw IllegalArgumentException("Cannot decode RmlUi texture '$path' (${bytes.size} bytes)", failure)
        }
        pixels.setBlending(Pixmap.Blending.None)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val color = pixels.getPixel(x, y)
            val a = color and 255
            val r = ((color ushr 24) * a + 127) / 255
            val g = (((color ushr 16) and 255) * a + 127) / 255
            val b = (((color ushr 8) and 255) * a + 127) / 255
            pixels.drawPixel(x, y, (r shl 24) or (g shl 16) or (b shl 8) or a)
        }
        val w = pixels.width; val h = pixels.height
        // RmlUi 用超出 0..1 的 UV 平铺背景。GLES 2 只保证宽高均为二次幂的图片可重复采样。
        val wrap = if (MathUtils.isPowerOfTwo(w) && MathUtils.isPowerOfTwo(h)) Texture.TextureWrap.Repeat
            else Texture.TextureWrap.ClampToEdge
        return longArrayOf(store(pixels, wrap), w.toLong(), h.toLong())
    }

    /** 移除纹理句柄并释放 GPU 纹理和原始像素，重复释放会触发异常。 */
    override fun releaseTexture(handle: Long) {
        val image = checkNotNull(images.remove(handle)) { "Unknown RmlUi texture $handle" }
        try { image.texture.dispose() } finally { image.pixels.dispose() }
    }

    /** 切换 GL 裁剪测试，开启时立即应用已保存的矩形。 */
    override fun enableScissor(enabled: Boolean) {
        scissor = enabled
        if (enabled) { Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST); applyScissor() }
        else Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
    }

    /** 保存逻辑裁剪矩形。开启裁剪时换算到背缓冲像素，向外取整并限制在缓冲区内。 */
    override fun setScissor(x: Int, y: Int, width: Int, height: Int) {
        scissorRect = intArrayOf(x, y, width.coerceAtLeast(0), height.coerceAtLeast(0))
        if (scissor) applyScissor()
    }

    private fun applyScissor() {
        val sx = Gdx.graphics.backBufferWidth.toDouble() / width
        val sy = Gdx.graphics.backBufferHeight.toDouble() / height
        val left = floor(scissorRect[0] * sx).toInt().coerceIn(0, Gdx.graphics.backBufferWidth)
        val right = ceil((scissorRect[0].toDouble() + scissorRect[2]) * sx).toInt().coerceIn(left, Gdx.graphics.backBufferWidth)
        val top = floor(scissorRect[1] * sy).toInt().coerceIn(0, Gdx.graphics.backBufferHeight)
        val bottom = ceil((scissorRect[1].toDouble() + scissorRect[3]) * sy).toInt().coerceIn(top, Gdx.graphics.backBufferHeight)
        Gdx.gl.glScissor(left, Gdx.graphics.backBufferHeight - bottom, right - left, bottom - top)
    }

    /** 复制按列存放的 16 个有限值，传 null 时恢复单位矩阵。 */
    override fun setTransform(matrix: FloatArray?) {
        if (matrix == null) transform.idt() else {
            require(matrix.size == 16 && matrix.all { it.isFinite() }) { "Invalid RmlUi transform" }
            transform.set(matrix)
        }
    }

    /** 优先使用注入的资源读取器。默认读取 libGDX 内部文件，拒绝空路径、绝对路径和上级目录。 */
    override fun readFile(path: String): ByteArray {
        resourceReader?.let { return it(path) }
        val normalized = path.replace('\\', '/').removePrefix("./")
        require(normalized.isNotBlank() && !normalized.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(normalized) && normalized.split('/').none { it == ".." }) { "Invalid RmlUi internal resource '$path'" }
        val file = Gdx.files.internal(normalized)
        check(file.exists() && !file.isDirectory) { "RmlUi internal resource missing: '$path' (resolved '${file.path()}')" }
        return try { file.readBytes() } catch (failure: Exception) {
            throw IllegalStateException("Cannot read RmlUi internal resource '$path'", failure)
        }
    }

    /** 同步转交动作标识，调用方负责推迟可能重入 JNI 的处理。 */
    override fun onAction(id: String) = action(id)
    /** 将级别不大于 1 的消息记为错误，其他消息写入普通应用日志。 */
    override fun log(level: Int, message: String) {
        if (level <= 1) Gdx.app.error("RmlUi", message) else Gdx.app.log("RmlUi", message)
    }
    /** 通过 libGDX 输入接口请求切换屏幕键盘。 */
    override fun keyboard(visible: Boolean) { Gdx.input.setOnscreenKeyboardVisible(visible) }

    /** 先让原生文档释放所持句柄，再释放剩余的网格、纹理、像素与着色器。 */
    override fun close() {
        if (closed) return
        closed = true
        val previous = handle
        handle = 0L
        try {
            if (previous != 0L) RmlNative.destroy(previous)
        } finally {
            geometry.values.flatten().forEach { it.dispose() }; geometry.clear()
            images.values.forEach { try { it.texture.dispose() } finally { it.pixels.dispose() } }; images.clear()
            shader.dispose()
        }
    }

    private companion object { const val MAX_VERTICES = 65_535; const val MAX_INDICES = 196_605 }
}
