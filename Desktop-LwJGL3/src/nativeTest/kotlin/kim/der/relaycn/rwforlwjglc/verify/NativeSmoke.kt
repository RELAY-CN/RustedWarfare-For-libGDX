package kim.der.relaycn.rwforlwjglc.verify

import kim.der.relaycn.rwforlwjglc.compat.AL
import kim.der.relaycn.rwforlwjglc.compat.Display
import kim.der.relaycn.rwforlwjglc.compat.DisplayMode
import kim.der.relaycn.rwforlwjglc.compat.FramePacer
import kim.der.relaycn.rwforlwjglc.compat.Mouse
import kim.der.relaycn.rwforlwjglc.runtime.GeneratedTexture
import kim.der.relaycn.rwforlwjglc.runtime.RuntimeFixes
import kim.der.relaycn.rwforlwjglc.runtime.TextureResources
import org.lwjgl.glfw.GLFW.glfwGetPrimaryMonitor
import org.lwjgl.glfw.GLFW.glfwGetVideoMode
import org.lwjgl.glfw.GLFW.glfwGetWindowMonitor
import org.lwjgl.glfw.GLFW.glfwSetWindowSize
import org.lwjgl.openal.AL10.AL_NO_ERROR
import org.lwjgl.openal.AL10.alDeleteBuffers
import org.lwjgl.openal.AL10.alDeleteSources
import org.lwjgl.openal.AL10.alGenBuffers
import org.lwjgl.openal.AL10.alGenSources
import org.lwjgl.openal.AL10.alGetError
import org.lwjgl.openal.AL10.alIsBuffer
import org.lwjgl.openal.AL10.alIsSource
import org.lwjgl.opengl.EXTFramebufferObject.GL_FRAMEBUFFER_BINDING_EXT
import org.lwjgl.opengl.EXTFramebufferObject.glIsFramebufferEXT
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.GL_NEAREST
import org.lwjgl.opengl.GL11.GL_NO_ERROR
import org.lwjgl.opengl.GL11.GL_TEXTURE_2D
import org.lwjgl.opengl.GL11.glBindTexture
import org.lwjgl.opengl.GL11.glDeleteTextures
import org.lwjgl.opengl.GL11.glGenTextures
import org.lwjgl.opengl.GL11.glGetError
import org.lwjgl.opengl.GL11.glGetInteger
import org.lwjgl.opengl.GL11.glIsTexture
import org.newdawn.slick.Image
import org.newdawn.slick.opengl.InternalTextureLoader
import org.newdawn.slick.opengl.SlickCallable
import org.newdawn.slick.opengl.TextureImpl
import org.newdawn.slick.opengl.pbuffer.GraphicsFactory
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.IOException
import java.lang.management.ManagementFactory
import java.lang.ref.WeakReference

object NativeSmoke {
    @JvmStatic
    fun main(args: Array<String>) {
        RuntimeFixes.initialize()
        Display.setDisplayMode(DisplayMode(256, 256))
        Display.create()
        try {
            verifyCapabilities()
            verifySafeBlockCleanup()
            check(Class.forName("com.corrodinggames.rts.java.s", false, javaClass.classLoader)
                .declaredMethods.none { it.name == "finalize" && it.parameterCount == 0 }) {
                "Texture finalizer must not release GL resources on the Finalizer thread"
            }
            verifyWindowSize()
            repeat(500) {
                val id = allocateTexture()
                val texture = TextureImpl("test-$it", GL_TEXTURE_2D, id)
                texture.release()
                check(texture.textureID == 0)
                TextureResources.drain()
                check(!glIsTexture(id)) { "Released texture remains allocated: $id" }
                val next = allocateTexture()
                texture.release()
                TextureResources.drain()
                check(glIsTexture(next)) { "Double release deleted a new allocation" }
                glDeleteTextures(next)
            }
            val previous = allocateTexture()
            val replacement = allocateTexture()
            val texture = TextureImpl("replace", GL_TEXTURE_2D, previous)
            texture.textureID = replacement
            TextureResources.drain()
            check(!glIsTexture(previous) && glIsTexture(replacement))
            texture.release()
            TextureResources.drain()
            check(!glIsTexture(replacement))

            val (reference, id) = abandonedTexture()
            val timeout = System.nanoTime() + 5_000_000_000L
            while ((reference.get() != null || glIsTexture(id)) && System.nanoTime() < timeout) {
                System.gc()
                Thread.sleep(20)
                TextureResources.drain()
            }
            check(reference.get() == null && !glIsTexture(id)) { "Unreferenced texture was not reclaimed" }
            check(glGetError() == GL_NO_ERROR)
            println("GL: 500 allocation/release cycles, replacement, double release and GC passed")
            verifyTextureCache()
            verifyOffscreenBuffers()

            verifyAudioStreams()
            AL.create()
            repeat(500) {
                val source = alGenSources()
                val buffer = alGenBuffers()
                check(alIsSource(source) && alIsBuffer(buffer))
                alDeleteSources(source)
                alDeleteBuffers(buffer)
                check(!alIsSource(source) && !alIsBuffer(buffer))
            }
            check(alGetError() == AL_NO_ERROR)
            AL.destroy()
            check(!AL.isCreated())
            println("AL: 500 source/buffer lifecycle cycles passed")

            val thread = ManagementFactory.getThreadMXBean()
            thread.isThreadCpuTimeEnabled = true
            val cpuStart = thread.currentThreadCpuTime
            val start = System.nanoTime()
            val pacer = FramePacer()
            repeat(120) { pacer.sync(60) }
            val elapsed = (System.nanoTime() - start) / 1_000_000
            val cpu = (thread.currentThreadCpuTime - cpuStart) / 1_000_000
            check(elapsed >= 1900 && cpu < 250) { "Frame pacing used $cpu ms CPU / $elapsed ms elapsed" }
            println("Pacer: 120 frames, elapsed=${elapsed}ms, threadCPU=${cpu}ms")
        } finally {
            Display.destroy()
        }
        Display.setDisplayMode(DisplayMode(288, 216))
        Display.create()
        try {
            verifyCapabilities()
            checkWindowSize(288, 216)
        } finally {
            Display.destroy()
        }
        println("Java ${Runtime.version().feature()} native smoke passed")
    }

    private fun verifyCapabilities() {
        val reported: Any = GraphicsFactory.getGLContextCapabilitiesCached()
        check(reported === GL.getCapabilities()) { "Slick did not return the current LWJGL capabilities" }
        check(GraphicsFactory::class.java.declaredFields.none { it.name == "cachedGLContextContextCapabilities" })
    }

    private fun verifySafeBlockCleanup() {
        val texture = TextureImpl("safe-block", GL_TEXTURE_2D, allocateTexture())
        val lastUsed = SlickCallable::class.java.getDeclaredField("lastUsed").apply { isAccessible = true }
        try {
            // 早退必须保持字段；正常离开必须先恢复绑定，再释放缓存强引用。
            lastUsed.set(null, texture)
            SlickCallable.leaveSafeBlock()
            check(lastUsed.get(null) === texture) { "Inline cleanup incorrectly changed the early return" }
            texture.bind()
            SlickCallable.enterSafeBlock()
            check(lastUsed.get(null) === texture)
            SlickCallable.leaveSafeBlock()
            check(lastUsed.get(null) == null) { "Slick retained the restored texture" }
            check(TextureImpl.getLastBind() === texture) { "Cleanup ran before restoring the texture binding" }
        } finally {
            lastUsed.set(null, null)
            texture.release()
            TextureResources.drain()
        }
        println("Inline RETURN: early return, binding restore and Shadow cleanup passed")
    }

    private fun checkWindowSize(width: Int, height: Int) {
        check(Display.getWidth() == width && Display.getHeight() == height) {
            "Expected ${width}x$height, got ${Display.getWidth()}x${Display.getHeight()}"
        }
    }

    private fun verifyWindowSize() {
        checkWindowSize(256, 256)
        Display.setDisplayMode(DisplayMode(350, 300))
        checkWindowSize(350, 300)
        Mouse.setCursorPosition(32, 40)
        val previousY = Mouse.getY()
        glfwSetWindowSize(Display.window(), 370, 320)
        Display.processMessages()
        checkWindowSize(370, 320)
        check(Mouse.getY() == previousY + 20) { "Mouse Y did not follow the new client height" }
        val monitor = glfwGetPrimaryMonitor()
        if (monitor != 0L) {
            val desktop = checkNotNull(glfwGetVideoMode(monitor))
            Display.setDisplayMode(DisplayMode(desktop.width(), desktop.height(), frequency = desktop.refreshRate()))
            Display.setFullscreen(true)
            check(glfwGetWindowMonitor(Display.window()) == monitor)
            checkWindowSize(desktop.width(), desktop.height())
            Display.setFullscreen(false)
            check(glfwGetWindowMonitor(Display.window()) == 0L)
        } else {
            println("Fullscreen check skipped: GLFW reports no monitor")
        }
        Display.setDisplayMode(DisplayMode(256, 256))
        checkWindowSize(256, 256)
    }

    private fun allocateTexture(): Int = glGenTextures().also {
        glBindTexture(GL_TEXTURE_2D, it)
        check(glIsTexture(it))
    }

    private fun abandonedTexture(): Pair<WeakReference<TextureImpl>, Int> {
        val id = allocateTexture()
        val texture = TextureImpl("gc", GL_TEXTURE_2D, id)
        TextureImpl.unbind()
        return WeakReference(texture) to id
    }

    private fun verifyTextureCache() {
        val bytes = java.io.ByteArrayOutputStream().also { output ->
            javax.imageio.ImageIO.write(
                java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                "png",
                output,
            )
        }.toByteArray()
        val loader = InternalTextureLoader.get()
        fun load() =
            loader.getTexture(ByteArrayInputStream(bytes), "cache-regression.png", false, GL_NEAREST) as TextureImpl
        val first = load()
        check(load() === first)
        first.release()
        val second = load()
        check(second !== first && second.textureID != 0) { "Same-frame reload returned a released texture" }
        first.release()
        check(load() === second) { "Double release invalidated a newer cached texture" }
        second.release()
        TextureResources.drain()
        println("Texture cache: same-frame reload and repeated release passed")
    }

    private data class Target(val image: WeakReference<Image>, val buffer: Int, val texture: Int)

    private fun createTarget(destroy: Boolean): Target {
        val image = Image(32, 32)
        check(image.texture is GeneratedTexture) { "NEW redirect did not create a GeneratedTexture" }
        val graphics = image.graphics
        val shared = image.getSubImage(0, 0, 16, 16)
        check(shared.graphics === graphics) { "Shared texture lost its offscreen graphics" }
        graphics.fillRect(0f, 0f, 8f, 8f)
        val buffer = glGetInteger(GL_FRAMEBUFFER_BINDING_EXT)
        check(buffer != 0 && glIsFramebufferEXT(buffer))
        graphics.flush()
        val target = Target(WeakReference(image), buffer, image.texture.textureID)
        if (destroy) {
            image.destroy()
        }
        TextureImpl.unbind()
        return target
    }

    private fun verifyOffscreenBuffers() {
        val released = createTarget(true)
        TextureResources.drain()
        check(!glIsFramebufferEXT(released.buffer) && !glIsTexture(released.texture))
        val orphan = createTarget(false)
        val deadline = System.nanoTime() + 5_000_000_000L
        while ((orphan.image.get() != null || glIsFramebufferEXT(orphan.buffer) || glIsTexture(orphan.texture)) &&
            System.nanoTime() < deadline
        ) {
            System.gc()
            Thread.sleep(20)
            TextureResources.drain()
        }
        check(orphan.image.get() == null && !glIsFramebufferEXT(orphan.buffer) && !glIsTexture(orphan.texture)) {
            "Abandoned target: image=${orphan.image.get() != null}, FBO=${glIsFramebufferEXT(
                orphan.buffer,
            )}, texture=${glIsTexture(orphan.texture)}"
        }
        println("FBO: shared texture, explicit destruction and abandoned render target passed")
    }

    private fun verifyAudioStreams() {
        var closed = false
        val source = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        val type = Class.forName("com.corrodinggames.rts.java.audio.lwjgl.ThreadedWrappingAudioInputStream")
        val stream = type.getConstructor(java.io.InputStream::class.java).newInstance(source) as Closeable
        stream.close()
        check(closed) { "Patched close did not close decoder source" }
        val input = type.getDeclaredField("bufferInputStream").apply {
            isAccessible = true
        }.get(stream) as java.io.InputStream
        try {
            input.read()
            error("Patched close left pipe open")
        } catch (_: IOException) {
            // 关闭后的管道按约定抛出 IOException。
        }
        println("Audio stream: real patched class closes decoder and pipe")
    }
}
