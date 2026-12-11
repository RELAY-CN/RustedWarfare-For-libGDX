package kim.der.relaycn.rwgdx.graphics

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.PixmapIO
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.PixmapTextureData
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.utils.ScreenUtils

/** 像素使用 ARGB，GPU/Pixmap 使用 RGBA；所有 GPU 操作必须在渲染线程。 */
class GdxImage private constructor(private var pixels: Pixmap) : AutoCloseable {
    /** 创建指定尺寸的空白 RGBA 图像。 */
    constructor(width: Int, height: Int) : this(Pixmap(width, height, Pixmap.Format.RGBA8888))
    /** 从 PNG 等图像字节创建图像。 */
    constructor(bytes: ByteArray) : this(Pixmap(bytes, 0, bytes.size))
    /** 图像像素宽度。 */
    val width: Int get() = pixels.width
    /** 图像像素高度。 */
    val height: Int get() = pixels.height
    private var gpu: Texture? = null
    internal var framebuffer: FrameBuffer? = null
    internal var rendered = false
    private var dirty = true
    private var closed = false
    init { pixels.setBlending(Pixmap.Blending.None) }

    /** 返回与当前 CPU 像素或离屏帧缓冲同步的 GPU 纹理。 */
    fun texture(): Texture {
        check(!closed) { "Image is closed" }
        framebuffer?.let { if (dirty) uploadTarget(); return it.colorBufferTexture }
        if (gpu == null) {
            // 像素由本对象维护，必须使用 unmanaged texture 才允许 Texture.draw 更新。
            GdxCanvas.flushActive()
            gpu = Texture(PixmapTextureData(pixels, pixels.format, false, false, false)); dirty = false
        }
        if (dirty) { GdxCanvas.flushActive(); gpu!!.draw(pixels, 0, 0); dirty = false }
        return gpu!!
    }

    internal fun target(): FrameBuffer {
        check(!closed) { "Image is closed" }
        if (framebuffer == null) {
            framebuffer = FrameBuffer(Pixmap.Format.RGBA8888, width, height, false)
            dirty = true
        }
        if (dirty) uploadTarget()
        return framebuffer!!
    }

    private fun uploadTarget() {
        GdxCanvas.flushActive()
        // FBO 原点在左下；CPU 的首行必须写入纹理的最后一行。
        val flipped = Pixmap(width, height, Pixmap.Format.RGBA8888)
        try {
            flipped.setBlending(Pixmap.Blending.None)
            for (y in 0 until height) for (x in 0 until width) flipped.drawPixel(x, height - y - 1, pixels.getPixel(x, y))
            framebuffer!!.colorBufferTexture.draw(flipped, 0, 0)
            dirty = false
        } finally { flipped.dispose() }
    }

    /** 将已经渲染到离屏帧缓冲的像素读回 CPU 图像。 */
    fun readPixels() {
        check(!closed)
        if (!rendered) return
        GdxCanvas.suspendActive()
        framebuffer!!.begin()
        try {
            val read = ScreenUtils.getFrameBufferPixmap(0, 0, width, height)
            try {
                for (y in 0 until height) for (x in 0 until width) pixels.drawPixel(x, y, read.getPixel(x, height - 1 - y))
            } finally { read.dispose() }
        } finally { framebuffer!!.end() }
        rendered = false
    }

    /** 读取指定坐标的 ARGB 像素。 */
    fun getPixel(x: Int, y: Int): Int {
        require(x in 0 until width && y in 0 until height)
        readPixels()
        val rgba = pixels.getPixel(x, y)
        return (rgba ushr 8) or (rgba shl 24)
    }

    /** 写入指定坐标的 ARGB 像素。 */
    fun setPixel(x: Int, y: Int, argb: Int) {
        require(x in 0 until width && y in 0 until height)
        readPixels()
        pixels.drawPixel(x, y, (argb shl 8) or (argb ushr 24))
        dirty = true
    }

    /** 强制将当前像素内容上传到 GPU。 */
    fun upload() {
        texture()
    }

    /** 创建指定尺寸的图像副本；可选择是否复制现有像素。 */
    fun copy(width: Int = this.width, height: Int = this.height, copyPixels: Boolean = true): GdxImage {
        readPixels()
        val result = GdxImage(width, height)
        if (copyPixels) result.pixels.drawPixmap(pixels, 0, 0, 0, 0, minOf(width, this.width), minOf(height, this.height))
        return result
    }

    /** 将当前像素内容读回并保存为 PNG 文件。 */
    fun save(file: FileHandle) { readPixels(); PixmapIO.writePNG(file, pixels) }
    /** 保留引擎仍引用的像素，释放属于当前宿主的 GPU 对象。 */
    fun releaseGraphics() {
        check(!closed)
        readPixels()
        GdxCanvas.suspendActive()
        framebuffer?.dispose(); gpu?.dispose()
        framebuffer = null; gpu = null; dirty = true
    }
    /** 释放图像拥有的 GPU 和 CPU 资源；重复关闭无操作。 */
    override fun close() {
        if (closed) return
        GdxCanvas.suspendActive()
        framebuffer?.dispose(); gpu?.dispose(); pixels.dispose()
        framebuffer = null; gpu = null; closed = true
    }
}
