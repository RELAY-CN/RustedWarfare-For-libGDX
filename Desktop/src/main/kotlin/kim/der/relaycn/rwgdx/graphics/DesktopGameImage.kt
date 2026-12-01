package kim.der.relaycn.rwgdx.graphics

import com.corrodinggames.rts.gameFramework.m.e

/** 原版缓存、队伍染色和克隆仍通过 m.e 协议访问像素。 */
class DesktopGameImage(val image: GdxImage) : e() {
    init { p = image.width; q = image.height; g() }
    override fun c(): e = this
    override fun h(): e = DesktopGameImage(image.copy())
    override fun a(width: Int, height: Int, copy: Boolean): e = DesktopGameImage(image.copy(width,height,copy))
    override fun a(x: Int, y: Int): Int = image.getPixel(x,y)
    override fun a(x: Int, y: Int, color: Int) = image.setPixel(x,y,color)
    override fun i() = image.readPixels()
    override fun j() = image.readPixels()
    override fun x() = image.readPixels()
    override fun k(): Boolean = true
    override fun p() = image.upload()
    override fun o() = image.close()
    override fun l(): Int = image.height
    override fun m(): Int = image.width
    override fun u(): Int = image.width * image.height * 4
}
