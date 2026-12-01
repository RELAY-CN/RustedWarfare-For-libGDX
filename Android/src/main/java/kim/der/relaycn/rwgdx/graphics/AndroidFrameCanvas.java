package kim.der.relaycn.rwgdx.graphics;

import android.graphics.*;
import com.corrodinggames.rts.zx.gameFramework.m.*;
import java.util.concurrent.locks.Lock;

/** 借用画布与 fi 共享同一 libGDX 状态栈；未使用的 Android 录制 API 明确拒绝。 */
final class AndroidFrameCanvas implements l {
    private final AndroidGameRenderer renderer;
    private boolean drawn;
    AndroidFrameCanvas(AndroidGameRenderer renderer) { this.renderer = renderer; }

    @Override public void a(float f2) {
        renderer.a(f2, 0f, 0f);
    }

    @Override public void a(float f2, float f3) {
        renderer.a(f2, f3);
    }

    @Override public void a(float f2, float f3, float f4) {
        renderer.a(f2, f3, f4);
    }

    @Override public void a(float f2, float f3, float f4, float f5) {
        renderer.a(new RectF(f2, f3, f4, f5));
    }

    @Override public void a(float f2, float f3, float f4, float f5, Paint paint) {
        renderer.a(f2, f3, f4, f5, paint);
    }

    @Override public void a(float f2, float f3, float f4, float f5, Region.Op op) {
        if (op != Region.Op.INTERSECT) throw new UnsupportedOperationException("Clip mode: " + op); renderer.a(new RectF(f2, f3, f4, f5));
    }

    @Override public void a(float f2, float f3, float f4, Paint paint) {
        renderer.a(f2, f3, f4, paint);
    }

    @Override public void a(float f2, float f3, Paint paint) {
        renderer.a(new float[]{f2, f3}, 2, paint);
    }

    @Override public void a(int n2) {
        renderer.b(n2);
    }

    @Override public void a(int n2, int n3, int n4) {
        renderer.b(Color.rgb(n2, n3, n4));
    }

    @Override public void a(int n2, int n3, int n4, int n5) {
        renderer.a(new Rect(n2, n3, n4, n5));
    }

    @Override public void a(int n2, PorterDuff.Mode mode) {
        if (mode == PorterDuff.Mode.CLEAR) renderer.b(0); else if (mode == PorterDuff.Mode.SRC) renderer.b(n2); else throw new UnsupportedOperationException("Color blend: " + mode);
    }

    @Override public void a(Bitmap bitmap) {
        throw new UnsupportedOperationException("Android Canvas command: a(Bitmap bitmap)");
    }

    @Override public void a(Canvas.VertexMode vertexMode, int n2, float[] fArray, int n3, float[] fArray2, int n4, int[] nArray, int n5, short[] sArray, int n6, int n7, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(Canvas.VertexMode vertexMode, int n2, float[] fArray, int n3, float[] fArray2, int n4, int[] nArray, int n5, short[] sArray, int n6, int n7, Paint paint)");
    }

    @Override public void a(DrawFilter drawFilter) {
        throw new UnsupportedOperationException("Android Canvas command: a(DrawFilter drawFilter)");
    }

    @Override public void a(Matrix matrix) {
        throw new UnsupportedOperationException("Android Canvas command: a(Matrix matrix)");
    }

    @Override public void a(Paint paint) {
        renderer.a(new Rect(0, 0, renderer.k(), renderer.l()), paint);
    }

    @Override public void a(Path path, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(Path path, Paint paint)");
    }

    @Override public void a(Picture picture) {
        throw new UnsupportedOperationException("Android Canvas command: a(Picture picture)");
    }

    @Override public void a(Picture picture, Rect rect) {
        throw new UnsupportedOperationException("Android Canvas command: a(Picture picture, Rect rect)");
    }

    @Override public void a(Picture picture, RectF rectF) {
        throw new UnsupportedOperationException("Android Canvas command: a(Picture picture, RectF rectF)");
    }

    @Override public void a(Rect rect) {
        renderer.a(rect);
    }

    @Override public void a(Rect rect, Paint paint) {
        renderer.a(rect, paint);
    }

    @Override public void a(Rect rect, Region.Op op) {
        if (op != Region.Op.INTERSECT) throw new UnsupportedOperationException("Clip mode: " + op); renderer.a(rect);
    }

    @Override public void a(RectF rectF) {
        renderer.a(rectF);
    }

    @Override public void a(RectF rectF, float f2, float f3, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(RectF rectF, float f2, float f3, Paint paint)");
    }

    @Override public void a(RectF rectF, float f2, float f3, boolean bl2, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(RectF rectF, float f2, float f3, boolean bl2, Paint paint)");
    }

    @Override public void a(RectF rectF, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(RectF rectF, Paint paint)");
    }

    @Override public void a(RectF rectF, Region.Op op) {
        if (op != Region.Op.INTERSECT) throw new UnsupportedOperationException("Clip mode: " + op); renderer.a(rectF);
    }

    @Override public void a(e e2) {
        throw new UnsupportedOperationException("Android Canvas command: a(e e2)");
    }

    @Override public void a(e e2, float f2, float f3, Paint paint) {
        renderer.b(e2, f2, f3, paint);
    }

    @Override public void a(e e2, int n2, int n3, float[] fArray, int n4, int[] nArray, int n5, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(e e2, int n2, int n3, float[] fArray, int n4, int[] nArray, int n5, Paint paint)");
    }

    @Override public void a(e e2, Matrix matrix, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(e e2, Matrix matrix, Paint paint)");
    }

    @Override public void a(e e2, Rect rect, Rect rect2, Paint paint) {
        renderer.a(e2, rect, rect2, paint);
    }

    @Override public void a(e e2, Rect rect, RectF rectF, Paint paint) {
        renderer.a(e2, rect, rectF, paint);
    }

    @Override public void a(m m2) {
        m2.a(renderer);
    }

    @Override public void a(CharSequence charSequence, int n2, int n3, float f2, float f3, Paint paint) {
        renderer.a(charSequence.subSequence(n2, n3).toString(), f2, f3, paint);
    }

    @Override public void a(String string2, float f2, float f3, Paint paint) {
        renderer.a(string2, f2, f3, paint);
    }

    @Override public void a(String string2, int n2, int n3, float f2, float f3, Paint paint) {
        renderer.a(string2.substring(n2, n3), f2, f3, paint);
    }

    @Override public void a(String string2, Path path, float f2, float f3, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(String string2, Path path, float f2, float f3, Paint paint)");
    }

    @Override public void a(String string2, float[] fArray, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(String string2, float[] fArray, Paint paint)");
    }

    @Override public void a(Lock lock) {
        lock.lock();
    }

    @Override public void a(boolean bl2) {
        drawn = bl2;
    }

    @Override public void a(char[] cArray, int n2, int n3, float f2, float f3, Paint paint) {
        renderer.a(new String(cArray, n2, n3), f2, f3, paint);
    }

    @Override public void a(char[] cArray, int n2, int n3, Path path, float f2, float f3, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(char[] cArray, int n2, int n3, Path path, float f2, float f3, Paint paint)");
    }

    @Override public void a(char[] cArray, int n2, int n3, float[] fArray, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(char[] cArray, int n2, int n3, float[] fArray, Paint paint)");
    }

    @Override public void a(float[] fArray, int n2, int n3, Paint paint) {
        for (int i = n2; i < n2 + n3; i += 4) renderer.a(fArray[i], fArray[i+1], fArray[i+2], fArray[i+3], paint);
    }

    @Override public void a(float[] fArray, Paint paint) {
        a(fArray, 0, fArray.length, paint);
    }

    @Override public void a(int[] nArray, int n2, int n3, float f2, float f3, int n4, int n5, boolean bl2, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(int[] nArray, int n2, int n3, float f2, float f3, int n4, int n5, boolean bl2, Paint paint)");
    }

    @Override public void a(int[] nArray, int n2, int n3, int n4, int n5, int n6, int n7, boolean bl2, Paint paint) {
        throw new UnsupportedOperationException("Android Canvas command: a(int[] nArray, int n2, int n3, int n4, int n5, int n6, int n7, boolean bl2, Paint paint)");
    }

    @Override public boolean a(fo fo2) {
        renderer.a(fo2); return true;
    }

    @Override public void a_() {
        renderer.h();
    }

    @Override public void b() {
        renderer.g();
    }

    @Override public void b(float f2, float f3) {
        throw new UnsupportedOperationException("Android Canvas command: b(float f2, float f3)");
    }

    @Override public void b(float f2, float f3, float f4, float f5) {
        renderer.a(f2, f3, f4, f5);
    }

    @Override public void b(float f2, float f3, float f4, float f5, Paint paint) {
        renderer.a(new RectF(f2, f3, f4, f5), paint);
    }

    @Override public void b(int n2) {
        throw new UnsupportedOperationException("Android Canvas command: b(int n2)");
    }

    @Override public void b(int n2, int n3, int n4, int n5) {
        renderer.b(Color.argb(n2, n3, n4, n5));
    }

    @Override public void b(Matrix matrix) {
        throw new UnsupportedOperationException("Android Canvas command: b(Matrix matrix)");
    }

    @Override public void b(RectF rectF, Paint paint) {
        renderer.a(rectF, paint);
    }

    @Override public void b(Lock lock) {
        lock.unlock();
    }

    @Override public void b(float[] fArray, int n2, int n3, Paint paint) {
        renderer.a(java.util.Arrays.copyOfRange(fArray, n2, n2 + n3), n3, paint);
    }

    @Override public void b(float[] fArray, Paint paint) {
        renderer.a(fArray, fArray.length, paint);
    }

    @Override public boolean b(fo fo2) {
        renderer.a(fo2); return true;
    }

    @Override public void c(float f2, float f3) {
        renderer.b(f2, f3);
    }

    @Override public void c(int n2) {
        throw new UnsupportedOperationException("Android Canvas command: c(int n2)");
    }

    @Override public boolean c() {
        return drawn;
    }

}
