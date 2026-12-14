package kim.der.relaycn.rwgdx.graphics

import com.corrodinggames.rts.gameFramework.m.e

/**
 * 原版缓存、队伍染色和克隆仍通过 m.e 协议访问像素。
 *
 * @property image 此包装对象持有的像素与纹理资源，调用 `o()` 时释放。
 */
class DesktopGameImage(val image: GdxImage) : e() {
    init { p = image.width; q = image.height; g() }
    /** 返回当前包装对象，供桌面渲染器取得底层图像。 */
    override fun c(): e = this
    /** 读回最新像素并创建同尺寸的独立副本。 */
    override fun h(): e = DesktopGameImage(image.copy())
    /** 创建指定尺寸的图像，copy 为 true 时从左上角复制两图的重叠区域。 */
    override fun a(width: Int, height: Int, copy: Boolean): e = DesktopGameImage(image.copy(width,height,copy))
    /** 读取指定像素的 ARGB 值，必要时先同步离屏绘制结果。 */
    override fun a(x: Int, y: Int): Int = image.getPixel(x,y)
    /** 写入指定像素的 ARGB 值，下一次使用纹理时同步修改。 */
    override fun a(x: Int, y: Int, color: Int) = image.setPixel(x,y,color)
    /** 在引擎访问像素前将离屏绘制结果读回 CPU。 */
    override fun i() = image.readPixels()
    /** 同步离屏像素，未发生绘制时直接返回。 */
    override fun j() = image.readPixels()
    /** 按引擎请求刷新 CPU 像素副本，保留 GPU 资源。 */
    override fun x() = image.readPixels()
    /** 告知引擎此实现支持直接访问像素。 */
    override fun k(): Boolean = true
    /** 将当前像素同步到 GPU 纹理。 */
    override fun p() = image.upload()
    /** 释放图像持有的像素、纹理和离屏帧缓冲。 */
    override fun o() = image.close()
    /** 返回图像的像素高度。 */
    override fun l(): Int = image.height
    /** 返回图像的像素宽度。 */
    override fun m(): Int = image.width
    /** 按每像素四字节估算一份像素缓冲的大小。 */
    override fun u(): Int = image.width * image.height * 4
}
