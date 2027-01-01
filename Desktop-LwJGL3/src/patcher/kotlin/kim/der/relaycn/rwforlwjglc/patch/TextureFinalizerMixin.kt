package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmDelete
import kim.der.relaycn.asm.api.annotation.AsmMixin

/** 移除原版纹理的终结器，避免与渲染线程的资源回收重复。 */
@AsmMixin("com/corrodinggames/rts/java/s")
object TextureFinalizerMixin {
    /** GL 资源由渲染线程回收，禁止原版 Finalizer 线程再次释放。 */
    @JvmStatic @AsmDelete("finalize()V")
    fun removeFinalizer() = Unit
}
