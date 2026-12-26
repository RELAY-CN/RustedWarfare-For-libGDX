package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwgdx.rmlui.RmlCallbacks
import kim.der.relaycn.rwgdx.rmlui.RmlNative
import java.io.File
import java.io.FileNotFoundException

/** 实际渲染字形，防止字体已注册却仍被样式转换替换成同一字体。 */
internal object OriginalFontCheck {
    fun verify(root: File) {
        var document = ""
        var next = 1L
        val geometry = mutableMapOf<Long, FloatArray>()
        val textures = mutableSetOf<Long>()
        val glyphs = mutableListOf<Float>()
        val errors = mutableListOf<String>()
        val callbacks = object : RmlCallbacks {
            override fun readFile(path: String) = if (path == "sample.rml") document.toByteArray()
                else File(root, originalInternalPath(originalResourcePath(path), true)).readBytes()
            override fun compileGeometry(vertices: FloatArray, indices: IntArray) = next++.also { geometry[it] = vertices }
            override fun renderGeometry(handle: Long, x: Float, y: Float, texture: Long) {
                check(texture in textures) { "字形未使用字体纹理" }
                geometry.getValue(handle).asList().chunked(8).forEach { vertex ->
                    glyphs += x + vertex[0]
                    glyphs += y + vertex[1]
                }
            }
            override fun generateTexture(rgba: ByteArray, width: Int, height: Int) = next++.also { textures += it }
            override fun releaseGeometry(handle: Long) { checkNotNull(geometry.remove(handle)) }
            override fun releaseTexture(handle: Long) { check(textures.remove(handle)) }
            override fun loadTexture(path: String): LongArray = error("意外的图片请求 $path")
            override fun log(level: Int, message: String) { if (level in 1..3) errors += message }
            override fun onAction(id: String) = error("意外的脚本 $id")
            override fun enableScissor(enabled: Boolean) = Unit
            override fun setScissor(x: Int, y: Int, width: Int, height: Int) = Unit
            override fun setTransform(matrix: FloatArray?) = Unit
            override fun keyboard(visible: Boolean) = Unit
        }
        val handle = RmlNative.create(callbacks, File(root, "font/DroidSansFallback.ttf").readBytes(), 800, 600, 1f)
        try {
            loadOriginalFonts(handle)
            fun sample(family: String, style: String = "normal", weight: Int = 400, text: String = "AVMWil Rusted Warfare"): List<Float> {
                document = "<rml><head><style>" + originalStyle("""
                    body { font-family: $family; font-size: 30; font-style: $style; font-weight: $weight; }
                """.trimIndent()) + "</style></head><body>$text</body></rml>"
                RmlNative.loadDocumentPath(handle, "sample.rml")
                glyphs.clear()
                RmlNative.render(handle)
                check(glyphs.isNotEmpty()) { "未绘制 $family $style $weight" }
                // 补字沿用主字体基线，比较轮廓和字距时消除整段文字的平移。
                val left = glyphs.filterIndexed { index, _ -> index % 2 == 0 }.min()
                val top = glyphs.filterIndexed { index, _ -> index % 2 == 1 }.min()
                return glyphs.mapIndexed { index, value -> value - if (index % 2 == 0) left else top }
            }
            val faces = listOf(sample("Delicious"), sample("Delicious", "italic"),
                sample("Delicious", weight = 700), sample("Delicious", "italic", 700))
            check(4 == faces.toSet().size) { "Delicious 字形被替换或字重、斜体未生效" }
            check(sample("fallback") !in faces) { "Delicious 被中文备用字体替换" }
            check(sample("Roboto") != sample("Roboto", weight = 700)) { "Roboto 字重未生效" }
            check(sample("notoSans", text = "中文字体") != sample("fallback", text = "中文字体"))
            check(sample("fallback", text = "铁锈战争") == sample("Delicious", text = "铁锈战争")) {
                "Delicious 缺失的中文没有按原版备用字体绘制"
            }
            check(errors.isEmpty()) { errors }
            for ((style, weight) in listOf("oblique" to 400, "normal" to 0, "normal" to 1001)) {
                check(runCatching {
                    RmlNative.loadFontFace(handle, "font/Delicious-Roman.otf", "invalid", style, weight)
                }.exceptionOrNull() is IllegalStateException)
            }
            check(runCatching {
                RmlNative.loadFontFace(handle, "font/missing-font.ttf", "missing", "normal", 400)
            }.exceptionOrNull() is FileNotFoundException) { "字体读取失败未保留原始异常" }
            check(runCatching { RmlNative.render(handle) }.exceptionOrNull() is IllegalStateException)
        } finally {
            RmlNative.destroy(handle)
        }
        check(geometry.isEmpty() && textures.isEmpty()) { "字体会话未释放渲染资源" }
        println("PASS: original font families, four Delicious faces, CJK fallback, invalid arguments and callback failure cleanup")
    }
}
