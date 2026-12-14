package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.openal.ALC
import org.lwjgl.openal.ALC10.alcCloseDevice
import org.lwjgl.openal.ALC10.alcCreateContext
import org.lwjgl.openal.ALC10.alcDestroyContext
import org.lwjgl.openal.ALC10.alcMakeContextCurrent
import org.lwjgl.openal.ALC10.alcOpenDevice
import java.nio.ByteBuffer
import java.nio.IntBuffer

/** 为原版音频模块维护一对共享的 OpenAL 设备和上下文。 */
object AL {
    private var device = 0L
    private var context = 0L

    /**
     * 打开默认设备并激活上下文，已有上下文时直接返回。
     *
     * @throws LWJGLException 设备无法打开或上下文初始化失败
     */
    @JvmStatic
    @Synchronized
    @Throws(LWJGLException::class)
    fun create() {
        if (context != 0L) {
            return
        }
        device = alcOpenDevice(null as ByteBuffer?)
        if (device == 0L) {
            throw LWJGLException("Cannot open OpenAL device")
        }
        try {
            context = alcCreateContext(device, null as IntBuffer?)
            if (context == 0L || !alcMakeContextCurrent(context)) {
                throw LWJGLException("Cannot create OpenAL context")
            }
            org.lwjgl.openal.AL.createCapabilities(ALC.createCapabilities(device))
        } catch (error: Throwable) {
            destroy()
            throw if (error is LWJGLException) error else LWJGLException(error)
        }
    }

    /** 是否持有非零上下文句柄。 */
    @JvmStatic
    fun isCreated(): Boolean = context != 0L

    /** 解除当前上下文绑定，先销毁上下文再关闭设备，可重复调用。 */
    @JvmStatic
    @Synchronized
    fun destroy() {
        if (context != 0L) {
            alcMakeContextCurrent(0)
            alcDestroyContext(context)
            context = 0
        }
        if (device != 0L) {
            alcCloseDevice(device)
            device = 0
        }
    }
}
