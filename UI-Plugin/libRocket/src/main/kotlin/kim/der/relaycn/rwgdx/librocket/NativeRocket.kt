package kim.der.relaycn.rwgdx.librocket

import com.ElementDocument
import com.Element
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch
import com.badlogic.gdx.utils.NumberUtils
import com.corrodinggames.librocket.b
import java.io.File

/** 真实原版 Rocket 产生几何与纹理；libGDX 只承担 GPU 提交。 */
internal class NativeRocket(private val resources: File) : b(), AutoCloseable {
    var event: (String) -> Unit = { error("Script bridge is not attached: $it") }
    var loaded: (String) -> Unit = {}
    var translate: (String) -> String = { it }
    private val batch = PolygonSpriteBatch(32760)
    private val textures = mutableMapOf<Int, Texture>()
    private val textureSources = mutableMapOf<Int, RocketTextureSource>()
    private val white = Pixmap(1, 1, Pixmap.Format.RGBA8888).let {
        it.setColor(1f, 1f, 1f, 1f); it.fill()
        try { Texture(it) } finally { it.dispose() }
    }

    fun frame(delta: Float) {
        require(delta.isFinite() && delta >= 0)
        update()
        batch.projectionMatrix.setToOrtho2D(0f, height.toFloat(), width.toFloat(), -height.toFloat())
        batch.begin()
        // 原版 postUpdate 在切页后会额外 render，仍须保持 batch 开启。
        try { render(); postUpdate() } finally { batch.end(); Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST) }
    }

    override fun HandleEvent(script: String) = event(script)
    // 原生层将非 null 视为替换后的 RML；原样返回会触发无穷重解析。
    override fun TranslateString(text: String): String? = translate(text).takeUnless { it == text }
    override fun newDocumentLoaded(document: ElementDocument) {
        if (height < 800) document.addClass("smallScreen")
        // 原版 convertTextOnPage 在载入后处理动态属性、标题阴影副本与 Unicode 字体类。
        for (element in document.allNestedChildren.filterIsInstance<Element>()) {
            val attributes = (0 until element.numAttributes).map {
                element.getAttributeKey(it) to element.getAttributeValue(it)
            }
            for ((name, value) in attributes) {
                when {
                    name == "childclone" && !value.equals("false", true) -> {
                        element.setAttribute(name, "false")
                        check(element.numChildren > 0) { "Original childclone has no child" }
                        val clone = element.getChild(0).clone()
                        clone.addClass("clone")
                        element.prependChild(clone)
                        clone.removeReference()
                    }
                    name == "nestedclone" && !value.equals("false", true) -> {
                        element.setAttribute(name, "false")
                        val clone = element.clone()
                        element.prependChild(clone)
                        clone.removeReference()
                    }
                    value.contains("\${") -> {
                        val converted = translate(value)
                        if (name == "_html") element.setInnerRML(converted)
                        else element.setAttribute(name.removePrefix("_"), converted)
                    }
                }
            }
        }
        loaded(document.documentPath)
        a(document, false)
    }
    override fun newDocumentShown(document: ElementDocument) { }

    override fun RenderGeometryPossiblyCompiled(positions: FloatArray, uv: FloatArray, colors: IntArray,
        indices: IntArray, texture: Int, x: Float, y: Float, compiled: com.`LibRocket$CompiledGeometry`?) {
        require(positions.size % 2 == 0 && uv.size == positions.size && colors.size * 2 == positions.size)
        require(indices.size % 3 == 0 && indices.all { it in colors.indices })
        // 展开每批三角形，避免原版的 32 位索引截断为 libGDX 的 16 位索引。
        for (start in indices.indices step 30000) {
            val count = minOf(30000, indices.size - start)
            val vertices = FloatArray(count * 5)
            repeat(count) { local ->
                val source = indices[start + local]
                vertices[local * 5] = positions[source * 2] + x
                vertices[local * 5 + 1] = positions[source * 2 + 1] + y
                val rgba = textureSources[texture]?.color(colors[source]) ?: Integer.reverseBytes(colors[source])
                vertices[local * 5 + 2] = NumberUtils.intToFloatColor(rgba)
                vertices[local * 5 + 3] = uv[source * 2]
                vertices[local * 5 + 4] = uv[source * 2 + 1]
            }
            val image = if (texture == 0) white else checkNotNull(textures[texture]) { "Unknown Rocket texture: $texture" }
            batch.draw(image, vertices, 0, vertices.size, ShortArray(count) { it.toShort() }, 0, count)
        }
    }

    override fun LoadTexture(id: Int, source: String): Boolean {
        // 隐藏地图模板保留原始占位符，由业务脚本克隆后填写真实缩略图。
        if (source == "_IMG_") return false
        val descriptor = RocketTextureSource.parse(source)
        val file = descriptor.file(resources)
        check(file.isFile) { "Rocket texture missing: $source ($file)" }
        val image = Texture(Gdx.files.absolute(file.absolutePath))
        image.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        textures.put(id, image)?.dispose()
        textureSources[id] = descriptor
        findTextureHolder(id).apply { width = image.width; height = image.height }
        return true
    }

    override fun GenerateTexture(id: Int, rgba: ByteArray): Boolean {
        val holder = findTextureHolder(id)
        require(holder.width > 0 && holder.height > 0 && holder.width.toLong() * holder.height * 4 == rgba.size.toLong())
        val pixmap = Pixmap(holder.width, holder.height, Pixmap.Format.RGBA8888)
        try {
            pixmap.pixels.put(rgba).flip()
            textures.put(id, Texture(pixmap))?.dispose()
        } finally { pixmap.dispose() }
        return true
    }

    override fun ReleaseTexture(id: Int) {
        if (batch.isDrawing) batch.flush()
        textures.remove(id)?.dispose()
        textureSources.remove(id)
        removeTextureHolder(id)
    }

    override fun EnableScissorRegion(enabled: Boolean) {
        if (batch.isDrawing) batch.flush()
        if (enabled) Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST) else Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
    }

    override fun SetScissorRegion(x: Int, y: Int, w: Int, h: Int) {
        if (batch.isDrawing) batch.flush()
        val sx = Gdx.graphics.backBufferWidth.toFloat() / width
        val sy = Gdx.graphics.backBufferHeight.toFloat() / height
        Gdx.gl.glScissor((x * sx).toInt(), ((height - y - h) * sy).toInt(), (w * sx).toInt(), (h * sy).toInt())
    }

    override fun close() {
        closeActiveDocument()
        clearHistory()
        textures.values.forEach { it.dispose() }; textures.clear()
        textureSources.clear()
        batch.dispose(); white.dispose()
    }
}
