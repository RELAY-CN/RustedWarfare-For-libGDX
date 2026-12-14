package kim.der.relaycn.rwforlwjglc.compat

import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.lwjgl.system.MemoryStack
import java.nio.FloatBuffer

/** 保留旧调用的描述符，仅适配 LWJGL3 的显式类型参数。 */
object LegacyGL {
    /** 以浮点分量设置顶点数组，步长按字节传入。 */
    @JvmStatic
    fun glVertexPointer(size: Int, stride: Int, data: FloatBuffer) =
        GL11.glVertexPointer(size, GL11.GL_FLOAT, stride, data)

    /** 以浮点分量设置颜色数组，步长按字节传入。 */
    @JvmStatic
    fun glColorPointer(size: Int, stride: Int, data: FloatBuffer) =
        GL11.glColorPointer(size, GL11.GL_FLOAT, stride, data)

    /** 以浮点分量设置纹理坐标数组，步长按字节传入。 */
    @JvmStatic
    fun glTexCoordPointer(size: Int, stride: Int, data: FloatBuffer) =
        GL11.glTexCoordPointer(size, GL11.GL_FLOAT, stride, data)

    /** 按程序和活动 uniform 索引查询名称，临时接收的大小与类型不向旧接口返回。 */
    @JvmStatic
    fun glGetActiveUniform(program: Int, index: Int, maxLength: Int): String = MemoryStack.stackPush().use { stack ->
        GL20.glGetActiveUniform(program, index, maxLength, stack.mallocInt(1), stack.mallocInt(1))
    }
}
