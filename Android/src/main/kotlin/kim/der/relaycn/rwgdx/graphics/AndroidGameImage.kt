package kim.der.relaycn.rwgdx.graphics

import android.graphics.Bitmap
import com.corrodinggames.rts.zx.gameFramework.m.e

/** 保留原版公开像素缓冲 j 的读写语义；GPU 副本由 GL 线程管理。 */
class AndroidGameImage internal constructor(
    var image: GdxImage,
    private val registry: MutableSet<AndroidGameImage>
) : e() {
    private var closed = false
    init { p = image.width; q = image.height; c(); registry.add(this) }
    override fun a(width: Int, height: Int): e = AndroidGameImage(GdxImage(width, height), registry).also { it.o = o }
    override fun d(): e {
        commitPixels()
        return AndroidGameImage(image.copy(), registry).also { it.o = o }
    }
    override fun b(x: Int, y: Int): Int = j?.get(y * p + x) ?: image.getPixel(x, y)
    override fun a(x: Int, y: Int, color: Int) {
        require(x in 0 until p && y in 0 until q)
        val buffer = j
        if (buffer != null) buffer[y * p + x] = color else image.setPixel(x, y, color)
    }
    override fun f() {
        image.readPixels()
        j = IntArray(p * q) { image.getPixel(it % p, it / p) }
    }
    internal fun commitPixels() {
        j?.let { buffer ->
            for (y in 0 until q) for (x in 0 until p) image.setPixel(x, y, buffer[y * p + x])
            j = null
        }
    }
    override fun j() { commitPixels(); image.upload(); e++ }
    override fun b(): Bitmap {
        commitPixels()
        return Bitmap.createBitmap(IntArray(p * q) { image.getPixel(it % p, it / p) }, p, q, Bitmap.Config.ARGB_8888)
    }
    override fun a(bitmap: Bitmap) {
        val replacement = GdxImage(bitmap.width, bitmap.height)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) replacement.setPixel(x, y, bitmap.getPixel(x, y))
        image.close(); image = replacement; p = bitmap.width; q = bitmap.height; j = null; c()
    }
    internal fun snapshot() { image.readPixels() }
    internal fun restoreContext() {
        // Core 的 Pixmap Texture 不受 libGDX 自动恢复管理；从上一帧 CPU 快照重建。
        commitPixels()
        val replacement = image.copy()
        image.close(); image = replacement
    }
    // 原版 i() 只丢弃 Bitmap，纹理仍可被绘制；完整释放仅由 renderer 生命周期触发。
    override fun i() { commitPixels(); k?.recycle(); k = null }
    internal fun dispose() {
        if (closed) return
        image.close(); j = null; registry.remove(this); closed = true
    }
    override fun l(): Int = p * q * 4
}
