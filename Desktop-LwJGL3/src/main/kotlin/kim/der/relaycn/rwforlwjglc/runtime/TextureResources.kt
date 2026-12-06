package kim.der.relaycn.rwforlwjglc.runtime

import kim.der.relaycn.asm.api.annotation.AsmInject
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.At
import kim.der.relaycn.asm.api.annotation.FieldValue
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.asm.api.annotation.Shift
import kim.der.relaycn.asm.api.annotation.This
import org.lwjgl.glfw.GLFW
import org.lwjgl.opengl.EXTFramebufferObject
import org.lwjgl.opengl.GL11
import org.newdawn.slick.opengl.InternalTextureLoader
import org.newdawn.slick.opengl.TextureImpl
import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue
import java.util.WeakHashMap

/** 显式释放和 GC 都在这里排队，由渲染线程销毁 GL 对象和离屏窗口。 */
@AsmMixin("org/newdawn/slick/opengl/pbuffer/FBOGraphics")
object TextureResources {
    private enum class Kind { TEXTURE, FRAMEBUFFER, WINDOW }
    private val pending = ReferenceQueue<Any>()
    private class Allocation(owner: Any, val kind: Kind, val handle: Long) : PhantomReference<Any>(owner, pending)
    private val owners = WeakHashMap<Any, Allocation>()

    // 弱键消失和引用入队之间有间隔，关闭上下文时还得靠 live 找到这些句柄。
    private val live = HashSet<Allocation>()

    @Synchronized
    private fun register(owner: Any, kind: Kind, handle: Long) {
        if (owners[owner]?.handle == handle) {
            return
        }
        owners.remove(owner)?.enqueue()
        if (handle == 0L) {
            return
        }
        val allocation = Allocation(owner, kind, handle)
        live.add(allocation)
        owners[owner] = allocation
    }

    @JvmStatic
    fun track(target: Any) = register(target, Kind.TEXTURE, (target as TextureImpl).textureID.toLong())

    /** 分配后立即登记；后续纹理创建或附件检查抛异常时，已分配的 FBO 仍能回收。 */
    @JvmStatic
    @AsmInject(method = "init()V", target = InjectionPoint.FIELD_ASSIGN,
        at = At(target = "org/newdawn/slick/opengl/pbuffer/FBOGraphics.FBO:I", shift = Shift.AFTER),
        require = 1, allow = 1)
    fun trackFramebuffer(@This target: Any, @FieldValue("FBO") id: Int) =
        register(target, Kind.FRAMEBUFFER, id.toLong())
    fun trackWindow(target: Any, handle: Long) = register(target, Kind.WINDOW, handle)

    @JvmStatic
    @Synchronized
    fun retire(target: Any) {
        owners.remove(target)?.enqueue()
    }

    @JvmStatic
    @Synchronized
    fun release(target: Any, cacheName: String?) {
        val texture = target as TextureImpl
        // 重复释放旧对象不能清除同名资源后来重新建立的缓存。
        val allocation = owners.remove(texture) ?: return
        allocation.enqueue()
        if (TextureImpl.getLastBind() === texture) {
            TextureImpl.bindNone()
        }
        // 同一帧可能再次加载这张纹理，返回前清掉旧缓存。
        cacheName?.let { InternalTextureLoader.get().clear(it) }
    }

    private fun destroy(allocation: Allocation) {
        when (allocation.kind) {
            Kind.TEXTURE -> GL11.glDeleteTextures(allocation.handle.toInt())
            Kind.FRAMEBUFFER -> EXTFramebufferObject.glDeleteFramebuffersEXT(allocation.handle.toInt())
            Kind.WINDOW -> GLFW.glfwDestroyWindow(allocation.handle)
        }
        allocation.clear()
    }

    @JvmStatic
    @Synchronized
    fun drain() {
        while (true) {
            val allocation = pending.poll() as Allocation? ?: break
            if (live.remove(allocation)) {
                destroy(allocation)
            }
        }
    }

    @JvmStatic
    @Synchronized
    fun shutdown() {
        live.forEach(::destroy)
        live.clear()
        owners.clear()
        while (pending.poll() != null) { /* 当前上下文的所有名称均已销毁。 */ }
    }
}
