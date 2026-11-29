package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.lwjgl.system.MemoryStack
import java.nio.FloatBuffer

/** 保留旧调用的描述符，仅适配 LWJGL3 的显式类型参数。 */
object LegacyGL {
    @JvmStatic
    fun glVertexPointer(size: Int, stride: Int, data: FloatBuffer) =
        GL11.glVertexPointer(size, GL11.GL_FLOAT, stride, data)

    @JvmStatic
    fun glColorPointer(size: Int, stride: Int, data: FloatBuffer) =
        GL11.glColorPointer(size, GL11.GL_FLOAT, stride, data)

    @JvmStatic
    fun glTexCoordPointer(size: Int, stride: Int, data: FloatBuffer) =
        GL11.glTexCoordPointer(size, GL11.GL_FLOAT, stride, data)

    @JvmStatic
    fun glGetActiveUniform(program: Int, index: Int, maxLength: Int): String = MemoryStack.stackPush().use { stack ->
        GL20.glGetActiveUniform(program, index, maxLength, stack.mallocInt(1), stack.mallocInt(1))
    }
}
