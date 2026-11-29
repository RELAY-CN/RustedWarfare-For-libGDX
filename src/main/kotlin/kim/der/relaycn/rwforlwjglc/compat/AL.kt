package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.openal.ALC
import org.lwjgl.openal.ALC10.alcCloseDevice
import org.lwjgl.openal.ALC10.alcCreateContext
import org.lwjgl.openal.ALC10.alcDestroyContext
import org.lwjgl.openal.ALC10.alcMakeContextCurrent
import org.lwjgl.openal.ALC10.alcOpenDevice
import java.nio.ByteBuffer
import java.nio.IntBuffer

object AL {
    private var device = 0L
    private var context = 0L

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

    @JvmStatic
    fun isCreated(): Boolean = context != 0L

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
