package kim.der.relaycn.rwforlwjglc.compat

/** 旧的 pbuffer 直绑扩展不在 GLFW 中提供，能力位始终关闭。 */
@Suppress("UNUSED_PARAMETER")
class RenderTexture(rgb: Boolean, rgba: Boolean, depth: Boolean, rectangle: Boolean, target: Int, mipmaps: Int) {
    init {
        throw UnsupportedOperationException("Render-to-texture uses framebuffer objects in LWJGL3")
    }
}
