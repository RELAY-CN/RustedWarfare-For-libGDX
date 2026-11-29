package kim.der.relaycn.rwforlwjglc.compat

data class DisplayMode @JvmOverloads constructor(
    val width: Int,
    val height: Int,
    val bitsPerPixel: Int = 32,
    val frequency: Int = 60,
) {
    fun isFullscreenCapable(): Boolean = true
    override fun toString(): String = "$width x $height x $bitsPerPixel @$frequency Hz"
}
