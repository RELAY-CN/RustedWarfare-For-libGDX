package kim.der.relaycn.rwgdx.graphics

import android.graphics.Bitmap
import com.corrodinggames.rts.gameFramework.m.e

/**
 * 保留原版公开像素缓冲 j 的读写语义；GPU 副本由 GL 线程管理。
 *
 * @property image 当前像素和纹理资源，更换位图或恢复上下文时会替换此对象。
 */
class AndroidGameImage internal constructor(
    var image: GdxImage,
    private val registry: MutableSet<AndroidGameImage>
) : e() {
    private var closed = false
    init { p = image.width; q = image.height; c(); registry.add(this) }
    /** 创建指定尺寸的空白图像，沿用当前注册表和图像标志。 */
    override fun a(width: Int, height: Int): e = AndroidGameImage(GdxImage(width, height), registry).also { it.o = o }
    /** 提交公开缓冲区的修改，再复制像素并向同一渲染器注册副本。 */
    override fun d(): e {
        commitPixels()
        return AndroidGameImage(image.copy(), registry).also { it.o = o }
    }
    /** 优先读取公开缓冲区 j 中的 ARGB 像素，未分配时直接访问底层图像。 */
    override fun b(x: Int, y: Int): Int = j?.get(y * p + x) ?: image.getPixel(x, y)
    /** 按图像边界校验坐标，将 ARGB 值写入当前缓冲区或底层图像。 */
    override fun a(x: Int, y: Int, color: Int) {
        require(x in 0 until p && y in 0 until q)
        val buffer = j
        if (buffer != null) buffer[y * p + x] = color else image.setPixel(x, y, color)
    }
    /** 从底层图像重新生成按行排列的公开 ARGB 数组 j，替换旧缓冲区。 */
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
    /** 写回并释放公开像素缓冲区，同步纹理后递增图像版本。 */
    override fun j() { commitPixels(); image.upload(); e++ }
    /** 提交缓冲区修改并返回独立的 ARGB_8888 位图。 */
    override fun b(): Bitmap {
        commitPixels()
        return Bitmap.createBitmap(IntArray(p * q) { image.getPixel(it % p, it / p) }, p, q, Bitmap.Config.ARGB_8888)
    }
    /** 复制传入位图的像素并释放旧图像，重置尺寸、中心和公开像素缓冲区。 */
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
    /** 写回像素并回收原版缓存的 Bitmap，保留可继续绘制的底层图像。 */
    override fun i() { commitPixels(); k?.recycle(); k = null }
    internal fun dispose() {
        if (closed) return
        image.close(); j = null; registry.remove(this); closed = true
    }
    /** 按每像素四字节估算一份像素缓冲的大小。 */
    override fun l(): Int = p * q * 4
}
