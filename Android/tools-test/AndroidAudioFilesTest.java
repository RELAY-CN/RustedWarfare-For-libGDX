import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.Arrays;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/** 使用真实音频文件管理器验证跨 Activity 保留与新进程残留回收。 */
public final class AndroidAudioFilesTest {
    public static void main(String[] args) throws Exception {
        Path root = java.nio.file.Files.createTempDirectory("android-audio-files-test-");
        Path directory = root.resolve("libgdx-audio");
        java.nio.file.Files.createDirectories(directory);
        Path stale = java.nio.file.Files.write(directory.resolve("previous-process.audio"), new byte[] {0});
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "android/content/Context", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC, "files", "Ljava/io/File;", null, null).visitEnd();
        var constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode(); constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN); constructor.visitMaxs(0, 0); constructor.visitEnd();
        var getFiles = writer.visitMethod(Opcodes.ACC_PUBLIC, "getFilesDir", "()Ljava/io/File;", null, null);
        getFiles.visitCode(); getFiles.visitVarInsn(Opcodes.ALOAD, 0);
        getFiles.visitFieldInsn(Opcodes.GETFIELD, "android/content/Context", "files", "Ljava/io/File;");
        getFiles.visitInsn(Opcodes.ARETURN); getFiles.visitMaxs(0, 0); getFiles.visitEnd(); writer.visitEnd();
        String typeName = "kim.der.relaycn.rwgdx.audio.AndroidAudioFiles";
        ClassLoader loader = new ClassLoader(AndroidAudioFilesTest.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if (!name.equals("android.content.Context") && !name.startsWith(typeName)) {
                        return super.loadClass(name, resolve);
                    }
                    Class<?> type = findLoadedClass(name);
                    if (type == null) {
                        byte[] code;
                        if (name.equals("android.content.Context")) code = writer.toByteArray();
                        else try (var input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                            code = input.readAllBytes();
                        } catch (java.io.IOException failure) { throw new ClassNotFoundException(name, failure); }
                        type = defineClass(name, code, 0, code.length);
                    }
                    if (resolve) resolveClass(type);
                    return type;
                }
            }
        };
        Files previous = Gdx.files;
        try {
            Gdx.files = (Files) Proxy.newProxyInstance(Files.class.getClassLoader(), new Class<?>[] {Files.class},
                    (proxy, method, values) -> new FileHandle((String) values[0]));
            Class<?> contextType = loader.loadClass("android.content.Context");
            Object context = contextType.getConstructor().newInstance();
            contextType.getField("files").set(context, root.toFile());
            Class<?> filesType = loader.loadClass(typeName);
            Object first = filesType.getConstructor(contextType).newInstance(context);
            Object second = filesType.getConstructor(contextType).newInstance(context);
            var copy = filesType.getMethod("copy", java.io.InputStream.class);
            byte[] content = {1, 2, 3, 4};
            FileHandle one = (FileHandle) copy.invoke(first, new ByteArrayInputStream(content));
            FileHandle two = (FileHandle) copy.invoke(second, new ByteArrayInputStream(content));
            check(!java.nio.file.Files.exists(stale), "上次进程遗留文件未回收");
            check(one.file().toPath().getParent().equals(directory), "音频仍放在可清理缓存中");
            check(Arrays.equals(content, one.readBytes()) && Arrays.equals(content, two.readBytes()), "音频流内容变化");
            ((AutoCloseable) first).close();
            check(!one.exists() && two.exists(), "工厂关闭影响另一工厂文件");
            ((AutoCloseable) second).close();
            check(!two.exists(), "关闭后遗留音频文件");
            System.out.println("PASS: Android audio storage and factory ownership");
        } finally {
            Gdx.files = previous;
            try (var paths = java.nio.file.Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    java.nio.file.Files.delete(path);
                }
            }
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
