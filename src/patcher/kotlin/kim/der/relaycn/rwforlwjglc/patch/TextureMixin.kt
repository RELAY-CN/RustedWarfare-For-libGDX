package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmInject
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.asm.api.annotation.Overwrite
import kim.der.relaycn.asm.api.annotation.Shadow
import kim.der.relaycn.rwforlwjglc.runtime.TextureResources

@AsmMixin("org/newdawn/slick/opengl/TextureImpl")
class TextureMixin {
    @field:Shadow
    @JvmField
    var cacheName: String? = null

    @field:Shadow
    @JvmField
    var ref: String? = null

    @field:Shadow
    @JvmField
    var textureID: Int = 0

    // 实例方法内联后，this 指向 Slick 正在创建的纹理。
    @AsmInject(
        method = "<init>(Ljava/lang/String;II)V",
        target = InjectionPoint.TAIL,
        inline = true,
        require = 1,
        allow = 1,
    )
    fun created() = TextureResources.track(this)

    @AsmInject(method = "setTextureID(I)V", target = InjectionPoint.TAIL, inline = true, require = 1, allow = 1)
    fun replaced() = TextureResources.track(this)

    @AsmInject(method = "reload()V", target = InjectionPoint.TAIL, inline = true, require = 1, allow = 1)
    fun reloaded() = TextureResources.track(this)

    @Overwrite(method = "release()V")
    fun release() {
        TextureResources.release(this, cacheName ?: ref)
        textureID = 0
    }
}
