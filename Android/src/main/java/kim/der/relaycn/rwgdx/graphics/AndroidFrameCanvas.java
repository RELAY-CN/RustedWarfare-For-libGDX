package kim.der.relaycn.rwgdx.graphics;

import android.graphics.*;
import com.corrodinggames.rts.gameFramework.m.*;
import java.util.concurrent.locks.Lock;

/**
 * 在 GL 线程将引擎的画布命令交给所属渲染器，与其共享变换和裁剪状态栈。
 *
 * <p>接口的重载名由引擎规定。不支持的原生绘制命令会抛出 {@link UnsupportedOperationException}。</p>
 */
final class AndroidFrameCanvas implements l {
    /** 借用的渲染器，由宿主管理其图像、程序和画布的生命周期。 */
    private final AndroidGameRenderer renderer;

    /** 引擎自行维护的状态，与渲染批次的提交时机无关。 */
    private boolean drawn;

    /**
     * 将本画布绑定到单个渲染器，后续命令始终使用该渲染器的当前绘图状态。
     *
     * @param renderer 提供变换、裁剪和绘制操作的渲染器
     */
    AndroidFrameCanvas(AndroidGameRenderer renderer) { this.renderer = renderer; }

    /**
     * 绕当前原点旋转画布。
     *
     * @param f2 旋转角度，单位为度
     */
    @Override public void a(float f2) {
        renderer.a(f2, 0f, 0f);
    }

    /**
     * 以当前原点为基准缩放坐标系。
     *
     * @param f2 横向缩放倍数
     * @param f3 纵向缩放倍数
     */
    @Override public void a(float f2, float f3) {
        renderer.a(f2, f3);
    }

    /**
     * 绕指定枢轴旋转画布。
     *
     * @param f2 旋转角度，单位为度
     * @param f3 枢轴横坐标
     * @param f4 枢轴纵坐标
     */
    @Override public void a(float f2, float f3, float f4) {
        renderer.a(f2, f3, f4);
    }

    /**
     * 用当前变换下矩形的轴对齐包围盒设置裁剪区域。
     *
     * @param f2 左边界
     * @param f3 上边界
     * @param f4 右边界
     * @param f5 下边界
     */
    @Override public void a(float f2, float f3, float f4, float f5) {
        renderer.a(new RectF(f2, f3, f4, f5));
    }

    /**
     * 连接两端点，线宽至少为一个逻辑单位。
     *
     * @param f2 起点横坐标
     * @param f3 起点纵坐标
     * @param f4 终点横坐标
     * @param f5 终点纵坐标
     * @param paint 绘制画笔，可为空
     */
    @Override public void a(float f2, float f3, float f4, float f5, Paint paint) {
        renderer.a(f2, f3, f4, f5, paint);
    }

    /**
     * 校验裁剪模式后，将浮点矩形作为新的裁剪区域。
     *
     * @param f2 左边界
     * @param f3 上边界
     * @param f4 右边界
     * @param f5 下边界
     * @param op 裁剪模式，仅接受 {@code INTERSECT}
     * @throws UnsupportedOperationException 请求其他裁剪模式
     */
    @Override public void a(float f2, float f3, float f4, float f5, Region.Op op) {
        if (op != Region.Op.INTERSECT) throw new UnsupportedOperationException("Clip mode: " + op); renderer.a(new RectF(f2, f3, f4, f5));
    }

    /**
     * 按画笔样式绘制圆形。
     *
     * @param f2 圆心横坐标
     * @param f3 圆心纵坐标
     * @param f4 半径
     * @param paint 绘制画笔，可为空
     */
    @Override public void a(float f2, float f3, float f4, Paint paint) {
        renderer.a(f2, f3, f4, paint);
    }

    /**
     * 绘制单个点，方形边长取自画笔线宽。
     *
     * @param f2 中心横坐标
     * @param f3 中心纵坐标
     * @param paint 绘制画笔，可为空
     */
    @Override public void a(float f2, float f3, Paint paint) {
        renderer.a(new float[]{f2, f3}, 2, paint);
    }

    /**
     * 用给定颜色清空当前绘制区域。
     *
     * @param n2 包含透明度的 ARGB 颜色
     */
    @Override public void a(int n2) {
        renderer.b(n2);
    }

    /**
     * 将三个颜色分量合成为不透明颜色后清屏。
     *
     * @param n2 红色分量
     * @param n3 绿色分量
     * @param n4 蓝色分量
     */
    @Override public void a(int n2, int n3, int n4) {
        renderer.b(Color.rgb(n2, n3, n4));
    }

    /**
     * 将整数边界转为矩形，按当前变换设置裁剪区域。
     *
     * @param n2 左边界
     * @param n3 上边界
     * @param n4 右边界
     * @param n5 下边界
     */
    @Override public void a(int n2, int n3, int n4, int n5) {
        renderer.a(new Rect(n2, n3, n4, n5));
    }

    /**
     * 按指定模式清屏，清除模式忽略输入颜色。
     *
     * @param n2 源颜色，按 ARGB 编码
     * @param mode 清为透明黑的 {@code CLEAR} 或写入源颜色的 {@code SRC}
     * @throws UnsupportedOperationException 使用其他混合模式
     */
    @Override public void a(int n2, PorterDuff.Mode mode) {
        if (mode == PorterDuff.Mode.CLEAR) renderer.b(0); else if (mode == PorterDuff.Mode.SRC) renderer.b(n2); else throw new UnsupportedOperationException("Color blend: " + mode);
    }

    /**
     * 拒绝直接提交 Android 位图。
     *
     * @param bitmap 原生位图
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Bitmap bitmap) {
        throw new UnsupportedOperationException("Android Canvas command: a(Bitmap bitmap)");
    }

    /**
     * 拒绝原生画布的顶点批量绘制。
     *
     * @param vertexMode 顶点连接方式
     * @param n2 顶点坐标分量数
     * @param fArray 顶点坐标
     * @param n3 坐标起始偏移
     * @param fArray2 纹理坐标
     * @param n4 纹理坐标偏移
     * @param nArray 顶点颜色
     * @param n5 颜色偏移
     * @param sArray 顶点索引
     * @param n6 索引偏移
     * @param n7 索引数量
     * @param paint 顶点画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Canvas.VertexMode vertexMode, int n2, float[] fArray, int n3, float[] fArray2, int n4, int[] nArray, int n5, short[] sArray, int n6, int n7, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(Canvas.VertexMode vertexMode, int n2, float[] fArray, int n3, float[] fArray2, int n4, int[] nArray, int n5, short[] sArray, int n6, int n7, Paint paint)");
    }

    /**
     * 当前渲染器不安装 Android 绘制过滤器。
     *
     * @param drawFilter 请求安装的过滤器
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(DrawFilter drawFilter) {
        throw new UnsupportedOperationException("Android Canvas command: a(DrawFilter drawFilter)");
    }

    /**
     * 不接受此矩阵命令。可通过旋转、缩放和平移入口调整变换。
     *
     * @param matrix Android 变换矩阵
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Matrix matrix) {
        throw new UnsupportedOperationException("Android Canvas command: a(Matrix matrix)");
    }

    /**
     * 用当前变换绘制覆盖画布逻辑宽高的矩形，仍受画笔样式影响。
     *
     * @param paint 绘制画笔，可为空
     */
    @Override public void a(Paint paint) {
        renderer.a(new Rect(0, 0, renderer.k(), renderer.l()), paint);
    }

    /**
     * 不支持任意路径绘制。
     *
     * @param path 图形路径
     * @param paint 路径画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Path path, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(Path path, Paint paint)");
    }

    /**
     * 不回放原生画布的录制命令。
     *
     * @param picture 录制的绘图指令
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Picture picture) {
        throw new UnsupportedOperationException("Android Canvas command: a(Picture picture)");
    }

    /**
     * 不支持将录制指令回放到整数矩形。
     *
     * @param picture 录制的绘图指令
     * @param rect 目标矩形
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Picture picture, Rect rect) {
        throw new UnsupportedOperationException("Android Canvas command: a(Picture picture, Rect rect)");
    }

    /**
     * 不支持将录制指令回放到浮点矩形。
     *
     * @param picture 录制的绘图指令
     * @param rectF 目标矩形
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(Picture picture, RectF rectF) {
        throw new UnsupportedOperationException("Android Canvas command: a(Picture picture, RectF rectF)");
    }

    /**
     * 按整数矩形设置裁剪。
     *
     * @param rect 裁剪边界，传入空值时取消裁剪
     */
    @Override public void a(Rect rect) {
        renderer.a(rect);
    }

    /**
     * 按边界差计算宽高并绘制整数矩形。
     *
     * @param rect 矩形边界
     * @param paint 绘制画笔，可为空
     */
    @Override public void a(Rect rect, Paint paint) {
        renderer.a(rect, paint);
    }

    /**
     * 校验模式后将整数矩形交给渲染器设置裁剪。
     *
     * @param rect 裁剪边界，传入空值时取消裁剪
     * @param op 裁剪模式，仅接受 {@code INTERSECT}
     * @throws UnsupportedOperationException 请求其他裁剪模式
     */
    @Override public void a(Rect rect, Region.Op op) {
        if (op != Region.Op.INTERSECT) throw new UnsupportedOperationException("Clip mode: " + op); renderer.a(rect);
    }

    /**
     * 按浮点矩形设置裁剪。
     *
     * @param rectF 裁剪边界，传入空值时取消裁剪
     */
    @Override public void a(RectF rectF) {
        renderer.a(rectF);
    }

    /**
     * 不支持带双轴圆角半径的矩形绘制。
     *
     * @param rectF 矩形边界
     * @param f2 横向半径
     * @param f3 纵向半径
     * @param paint 圆角矩形画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(RectF rectF, float f2, float f3, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(RectF rectF, float f2, float f3, Paint paint)");
    }

    /**
     * 不支持按起始角和扫过角绘制圆弧。
     *
     * @param rectF 圆弧外接矩形
     * @param f2 起始角度
     * @param f3 扫过角度
     * @param bl2 是否连接圆心
     * @param paint 圆弧画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(RectF rectF, float f2, float f3, boolean bl2, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(RectF rectF, float f2, float f3, boolean bl2, Paint paint)");
    }

    /**
     * 此重载不处理矩形绘制。绘制矩形请使用 {@link #b(RectF, Paint)}。
     *
     * @param rectF 图形外接矩形
     * @param paint 图形画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(RectF rectF, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(RectF rectF, Paint paint)");
    }

    /**
     * 校验模式后将浮点矩形交给渲染器设置裁剪。
     *
     * @param rectF 裁剪边界，传入空值时取消裁剪
     * @param op 裁剪模式，仅接受 {@code INTERSECT}
     * @throws UnsupportedOperationException 请求其他裁剪模式
     */
    @Override public void a(RectF rectF, Region.Op op) {
        if (op != Region.Op.INTERSECT) throw new UnsupportedOperationException("Clip mode: " + op); renderer.a(rectF);
    }

    /**
     * 借用的帧画布不接受单独指定引擎图像的命令。
     *
     * @param e2 引擎图像
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(e e2) {
        throw new UnsupportedOperationException("Android Canvas command: a(e e2)");
    }

    /**
     * 从给定左上角按原尺寸绘制整图，画笔颜色只提供透明度。
     *
     * @param e2 引擎图像
     * @param f2 左边界
     * @param f3 上边界
     * @param paint 图像画笔，可为空
     */
    @Override public void a(e e2, float f2, float f3, Paint paint) {
        renderer.b(e2, f2, f3, paint);
    }

    /**
     * 不支持按变形网格绘制图像。
     *
     * @param e2 引擎图像
     * @param n2 网格列数
     * @param n3 网格行数
     * @param fArray 顶点坐标
     * @param n4 坐标偏移
     * @param nArray 顶点颜色
     * @param n5 颜色偏移
     * @param paint 图像画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(e e2, int n2, int n3, float[] fArray, int n4, int[] nArray, int n5, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(e e2, int n2, int n3, float[] fArray, int n4, int[] nArray, int n5, Paint paint)");
    }

    /**
     * 不支持为单张图像传入 Android 变换矩阵。
     *
     * @param e2 引擎图像
     * @param matrix 图像变换矩阵
     * @param paint 图像画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(e e2, Matrix matrix, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(e e2, Matrix matrix, Paint paint)");
    }

    /**
     * 将源图像区域缩放到整数目标矩形。
     *
     * @param e2 引擎图像
     * @param rect 源像素范围
     * @param rect2 目标矩形
     * @param paint 图像画笔，可为空
     */
    @Override public void a(e e2, Rect rect, Rect rect2, Paint paint) {
        renderer.a(e2, rect, rect2, paint);
    }

    /**
     * 将源像素区域缩放到浮点边界，保留目标位置的小数部分。
     *
     * @param e2 引擎图像
     * @param rect 源像素范围
     * @param rectF 目标矩形
     * @param paint 图像画笔，可为空
     */
    @Override public void a(e e2, Rect rect, RectF rectF, Paint paint) {
        renderer.a(e2, rect, rectF, paint);
    }

    /**
     * 在当前线程同步调用绘图回调，传入所属渲染器。
     *
     * @param m2 引擎提供的绘图回调
     */
    @Override public void a(m m2) {
        m2.a(renderer);
    }

    /**
     * 截取字符序列的半开区间，转为字符串后按基线绘制。
     *
     * @param charSequence 原始文本
     * @param n2 起始下标，含
     * @param n3 结束下标，不含
     * @param f2 文字对齐锚点的横坐标
     * @param f3 基线纵坐标
     * @param paint 文字画笔
     * @throws IndexOutOfBoundsException 下标越界或起点超过终点
     */
    @Override public void a(CharSequence charSequence, int n2, int n3, float f2, float f3, Paint paint) {
        renderer.a(charSequence.subSequence(n2, n3).toString(), f2, f3, paint);
    }

    /**
     * 按画笔指定的字号与对齐方式绘制完整字符串。
     *
     * @param string2 待绘制的文字
     * @param f2 文字对齐锚点的横坐标
     * @param f3 基线纵坐标
     * @param paint 文字画笔
     */
    @Override public void a(String string2, float f2, float f3, Paint paint) {
        renderer.a(string2, f2, f3, paint);
    }

    /**
     * 绘制指定子串，第二个下标表示结束位置。
     *
     * @param string2 原始文本
     * @param n2 起始下标，含
     * @param n3 结束下标，不含
     * @param f2 文字对齐锚点的横坐标
     * @param f3 基线纵坐标
     * @param paint 文字画笔
     * @throws IndexOutOfBoundsException 下标越界或起点超过终点
     */
    @Override public void a(String string2, int n2, int n3, float f2, float f3, Paint paint) {
        renderer.a(string2.substring(n2, n3), f2, f3, paint);
    }

    /**
     * 不支持让字符串沿路径排版。
     *
     * @param string2 待排版的文字
     * @param path 文字路径
     * @param f2 沿路径偏移量
     * @param f3 垂直于路径的偏移量
     * @param paint 文字画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(String string2, Path path, float f2, float f3, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(String string2, Path path, float f2, float f3, Paint paint)");
    }

    /**
     * 不支持逐字符指定字符串的绘制位置。
     *
     * @param string2 待排版的文字
     * @param fArray 逐字符坐标
     * @param paint 文字画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(String string2, float[] fArray, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(String string2, float[] fArray, Paint paint)");
    }

    /**
     * 在当前线程获取调用方的锁，与 {@link #b(Lock)} 配对。
     *
     * @param lock 保护绘图操作的锁
     */
    @Override public void a(Lock lock) {
        lock.lock();
    }

    /**
     * 更新由引擎维护的绘制标记，绘制命令本身不会更新它。
     *
     * @param bl2 供后续查询的标记值
     */
    @Override public void a(boolean bl2) {
        drawn = bl2;
    }

    /**
     * 按偏移和长度构造字符串后绘制。
     *
     * @param cArray 字符缓冲区
     * @param n2 首字符下标
     * @param n3 字符个数
     * @param f2 文字对齐锚点的横坐标
     * @param f3 基线纵坐标
     * @param paint 文字画笔
     * @throws IndexOutOfBoundsException 指定片段超出缓冲区或长度为负
     */
    @Override public void a(char[] cArray, int n2, int n3, float f2, float f3, Paint paint) {
        renderer.a(new String(cArray, n2, n3), f2, f3, paint);
    }

    /**
     * 不支持沿路径排版字符数组片段。
     *
     * @param cArray 字符缓冲区
     * @param n2 首字符下标
     * @param n3 字符个数
     * @param path 文字路径
     * @param f2 沿路径偏移量
     * @param f3 垂直于路径的偏移量
     * @param paint 文字画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(char[] cArray, int n2, int n3, Path path, float f2, float f3, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(char[] cArray, int n2, int n3, Path path, float f2, float f3, Paint paint)");
    }

    /**
     * 不支持为字符数组片段指定逐字符位置。
     *
     * @param cArray 字符缓冲区
     * @param n2 首字符下标
     * @param n3 字符个数
     * @param fArray 逐字符坐标
     * @param paint 文字画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(char[] cArray, int n2, int n3, float[] fArray, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(char[] cArray, int n2, int n3, float[] fArray, Paint paint)");
    }

    /**
     * 从偏移处每四个分量取一条独立线段，不连接相邻线段。
     *
     * @param fArray 按起点、终点排列的横纵坐标
     * @param n2 起始分量下标
     * @param n3 分量数，调用方须提供完整的四元组
     * @param paint 绘制画笔，可为空
     * @throws ArrayIndexOutOfBoundsException 读取端点时越过数组边界
     */
    @Override public void a(float[] fArray, int n2, int n3, Paint paint) {
        for (int i = n2; i < n2 + n3; i += 4) renderer.a(fArray[i], fArray[i+1], fArray[i+2], fArray[i+3], paint);
    }

    /**
     * 以整个数组为输入绘制互相独立的线段。
     *
     * @param fArray 每四个分量依次为两端点的横纵坐标
     * @param paint 绘制画笔，可为空
     * @throws ArrayIndexOutOfBoundsException 最后一组端点不完整
     */
    @Override public void a(float[] fArray, Paint paint) {
        a(fArray, 0, fArray.length, paint);
    }

    /**
     * 不支持从颜色数组直接绘制到浮点位置。
     *
     * @param nArray 像素颜色数组
     * @param n2 首个像素下标
     * @param n3 相邻行起点的下标差
     * @param f2 目标左边界
     * @param f3 目标上边界
     * @param n4 图像宽度
     * @param n5 图像高度
     * @param bl2 是否使用透明通道
     * @param paint 图像画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(int[] nArray, int n2, int n3, float f2, float f3, int n4, int n5, boolean bl2, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(int[] nArray, int n2, int n3, float f2, float f3, int n4, int n5, boolean bl2, Paint paint)");
    }

    /**
     * 不支持从颜色数组直接绘制到整数位置。
     *
     * @param nArray 像素颜色数组
     * @param n2 首个像素下标
     * @param n3 相邻行起点的下标差
     * @param n4 目标左边界
     * @param n5 目标上边界
     * @param n6 图像宽度
     * @param n7 图像高度
     * @param bl2 是否使用透明通道
     * @param paint 图像画笔
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void a(int[] nArray, int n2, int n3, int n4, int n5, int n6, int n7, boolean bl2, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(int[] nArray, int n2, int n3, int n4, int n5, int n6, int n7, boolean bl2, Paint paint)");
    }

    /**
     * 按着色器对象复用缓存，带有重编译标记时先释放旧程序。
     *
     * @param fo2 待准备的着色器
     * @return 渲染器完成处理后返回真
     * @throws IllegalStateException 着色器编译失败
     */
    @Override public boolean a(fo fo2) {
        renderer.a(fo2); return true;
    }

    /**
     * 恢复最近一次保存的变换和裁剪。
     *
     * @throws IllegalStateException 共享画布状态栈为空
     */
    @Override public void a_() {
        renderer.h();
    }

    /** 把当前变换与裁剪压入共享状态栈，供 {@link #a_()} 恢复。 */
    @Override public void b() {
        renderer.g();
    }

    /**
     * 不支持双轴错切变换。
     *
     * @param f2 横向错切系数
     * @param f3 纵向错切系数
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void b(float f2, float f3) {
        throw new UnsupportedOperationException("Android Canvas command: b(float f2, float f3)");
    }

    /**
     * 绕指定固定点分别缩放横轴和纵轴。
     *
     * @param f2 横向缩放倍数
     * @param f3 纵向缩放倍数
     * @param f4 固定点横坐标
     * @param f5 固定点纵坐标
     */
    @Override public void b(float f2, float f3, float f4, float f5) {
        renderer.a(f2, f3, f4, f5);
    }

    /**
     * 由四条边界构造浮点矩形，按画笔样式绘制。
     *
     * @param f2 左边界
     * @param f3 上边界
     * @param f4 右边界
     * @param f5 下边界
     * @param paint 绘制画笔，可为空
     */
    @Override public void b(float f2, float f3, float f4, float f5, Paint paint) {
        renderer.a(new RectF(f2, f3, f4, f5), paint);
    }

    /**
     * 此重载不操作画布状态栈，恢复最近保存的状态请使用 {@link #a_()}。
     *
     * @param n2 引擎传入的状态参数
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void b(int n2) {
        throw new UnsupportedOperationException("Android Canvas command: b(int n2)");
    }

    /**
     * 按透明度、红、绿、蓝四个分量合成清屏颜色。
     *
     * @param n2 透明度分量
     * @param n3 红色分量
     * @param n4 绿色分量
     * @param n5 蓝色分量
     */
    @Override public void b(int n2, int n3, int n4, int n5) {
        renderer.b(Color.argb(n2, n3, n4, n5));
    }

    /**
     * 不支持通过此入口直接设置画布矩阵。
     *
     * @param matrix Android 变换矩阵
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void b(Matrix matrix) {
        throw new UnsupportedOperationException("Android Canvas command: b(Matrix matrix)");
    }

    /**
     * 按浮点矩形的边界差绘制填充或描边。
     *
     * @param rectF 矩形边界
     * @param paint 绘制画笔，可为空
     */
    @Override public void b(RectF rectF, Paint paint) {
        renderer.a(rectF, paint);
    }

    /**
     * 释放先前由 {@link #a(Lock)} 获取的锁。
     *
     * @param lock 当前线程持有的锁
     */
    @Override public void b(Lock lock) {
        lock.unlock();
    }

    /**
     * 复制指定范围后按坐标对绘点，末端超过数组长度时复制操作会用零补齐。
     *
     * @param fArray 交替排列的横纵坐标
     * @param n2 起始分量下标
     * @param n3 要复制的分量数，须为偶数
     * @param paint 绘制画笔，可为空
     * @throws IllegalArgumentException 分量数为负或奇数
     * @throws ArrayIndexOutOfBoundsException 起始下标超出可复制范围
     */
    @Override public void b(float[] fArray, int n2, int n3, Paint paint) {
        renderer.a(java.util.Arrays.copyOfRange(fArray, n2, n2 + n3), n3, paint);
    }

    /**
     * 直接使用原数组中全部横纵坐标对绘点。
     *
     * @param fArray 长度为偶数的交错坐标数组
     * @param paint 绘制画笔，可为空
     * @throws IllegalArgumentException 坐标分量数为奇数
     */
    @Override public void b(float[] fArray, Paint paint) {
        renderer.a(fArray, fArray.length, paint);
    }

    /**
     * 与 {@link #a(fo)} 共用渲染器的着色器缓存和重编译逻辑。
     *
     * @param fo2 待准备的着色器
     * @return 渲染器完成处理后返回真
     * @throws IllegalStateException 着色器编译失败
     */
    @Override public boolean b(fo fo2) {
        renderer.a(fo2); return true;
    }

    /**
     * 平移当前坐标系。
     *
     * @param f2 横向偏移量
     * @param f3 纵向偏移量
     */
    @Override public void c(float f2, float f3) {
        renderer.b(f2, f3);
    }

    /**
     * 此单参数状态命令不会改变共享画布。
     *
     * @param n2 引擎传入的状态参数
     * @throws UnsupportedOperationException 此后端未实现该命令
     */
    @Override public void c(int n2) {
        throw new UnsupportedOperationException("Android Canvas command: c(int n2)");
    }

    /**
     * 查询调用方显式设置的绘制标记。
     *
     * @return 最近一次 {@link #a(boolean)} 写入的值，初始为假
     */
    @Override public boolean c() {
        return drawn;
    }

}
