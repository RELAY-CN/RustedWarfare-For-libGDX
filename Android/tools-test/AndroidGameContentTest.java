import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;
import com.corrodinggames.rts.gameFramework.k;

/** 使用原版本地文件模式，直接验证生产文件名边界和 Storage 文件对事务。 */
public final class AndroidGameContentTest {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            runWithJvmLogging();
            return;
        }
        Class<?> companion = Class.forName("kim.der.relaycn.rwgdx.host.AndroidGameContent$Companion");
        Object target = companion.getConstructors()[0].newInstance(new Object[] {null});
        Method safe = Arrays.stream(companion.getMethods()).filter(it -> it.getName().startsWith("isSafeName$")).findFirst().orElseThrow();
        Method save = Arrays.stream(companion.getMethods()).filter(it -> it.getName().startsWith("saveName$")).findFirst().orElseThrow();
        for (String name : new String[] {"", " ", ".", "..", "../escape", "dir/file", "dir\\file", "C:save", "bad\u0000name", "bad\nname", " name", "name ", "name.", "x".repeat(181)}) {
            if ((Boolean) safe.invoke(target, name)) throw new AssertionError("接受了非法文件名：" + name);
            try {
                save.invoke(target, name);
                throw new AssertionError("非法名称绕过保存入口：" + name);
            } catch (InvocationTargetException expected) {
                if (!(expected.getCause() instanceof IllegalArgumentException)) throw expected;
            }
        }
        for (String name : new String[] {"战役存档", "Battle 1", "name.rwsave"}) {
            if (!(Boolean) safe.invoke(target, name)) throw new AssertionError("拒绝了合法文件名");
            String expected = name.endsWith(".rwsave") ? name : name + ".rwsave";
            if (!expected.equals(save.invoke(target, name))) throw new AssertionError("存档扩展名错误");
        }
        Method transfer = Arrays.stream(companion.getMethods()).filter(it -> it.getName().startsWith("transferFiles$")).findFirst().orElseThrow();
        Method delete = Arrays.stream(companion.getMethods()).filter(it -> it.getName().startsWith("deleteFiles$")).findFirst().orElseThrow();
        Path root = Files.createTempDirectory("rw-android-content-");
        boolean desktopFiles = k.aR;
        // Android 模式会把 Windows 盘符误认成 assets；本地模式仍调用原版 Storage 读写和改名。
        k.aR = true;
        try {
            Path source = root.resolve("pending.rwsave"), destination = root.resolve("save.rwsave");
            Files.writeString(source, "save");
            Files.writeString(Path.of(source + ".map"), "map");
            transfer.invoke(target, source.toFile(), destination.toFile(), false);
            if (!"save".equals(Files.readString(destination)) || !"map".equals(Files.readString(Path.of(destination + ".map")))) throw new AssertionError("publish lost file pair");
            if (Files.exists(source) || Files.exists(Path.of(source + ".map"))) throw new AssertionError("publish retained source pair");
            Files.writeString(source, "replacement");
            try {
                transfer.invoke(target, source.toFile(), destination.toFile(), false);
                throw new AssertionError("overwrite should reject");
            } catch (InvocationTargetException expected) {
                if (!(expected.getCause() instanceof IllegalStateException)
                        || !"同名存档或附属地图已存在".equals(expected.getCause().getMessage())) {
                    throw expected;
                }
            }
            if (!"save".equals(Files.readString(destination))) throw new AssertionError("rejected publish changed old save");
            if (!"map".equals(Files.readString(Path.of(destination + ".map")))) throw new AssertionError("rejected publish changed old map");
            if (!"replacement".equals(Files.readString(source))) throw new AssertionError("rejected publish changed source");
            Files.writeString(Path.of(source + ".map"), "replacement map");
            File failingSource = new File(source.toString()) {
                @Override public boolean renameTo(File next) { return false; }
            };
            try {
                transfer.invoke(target, failingSource, destination.toFile(), true);
                throw new AssertionError("rename failure should propagate");
            } catch (InvocationTargetException expected) {
                if (!(expected.getCause() instanceof IllegalStateException)
                        || !"存档改名失败".equals(expected.getCause().getMessage())) {
                    throw expected;
                }
            }
            if (!"save".equals(Files.readString(destination)) || !"map".equals(Files.readString(Path.of(destination + ".map")))) throw new AssertionError("rollback lost old pair");
            if (!"replacement".equals(Files.readString(source)) || !"replacement map".equals(Files.readString(Path.of(source + ".map")))) throw new AssertionError("rollback lost source pair");
            Files.delete(Path.of(source + ".map"));
            transfer.invoke(target, source.toFile(), destination.toFile(), true);
            if (!"replacement".equals(Files.readString(destination))) throw new AssertionError("overwrite lost new save");
            if (Files.exists(Path.of(destination + ".map"))) throw new AssertionError("stale map retained");
            Files.writeString(Path.of(destination + ".map"), "replacement map");
            delete.invoke(target, destination.toFile());
            if (Files.exists(destination) || Files.exists(Path.of(destination + ".map"))) throw new AssertionError("delete left file pair");
            try (var files = Files.list(root)) {
                if (files.findAny().isPresent()) throw new AssertionError("transaction left temporary files");
            }
        } finally {
            k.aR = desktopFiles;
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
        System.out.println("PASS: filename boundary and production Storage file-pair publish, overwrite protection, rollback and delete");
    }

    private static void runWithJvmLogging() throws Exception {
        Path runtime = Files.createTempDirectory("rw-android-storage-runtime-");
        try {
            // SDK 的 Log.d 只有抛异常的桩；仅替换设备日志边界，保留原版文件操作。
            Path logger = runtime.resolve("android/util/Log.java");
            Files.createDirectories(logger.getParent());
            Files.writeString(logger, """
                    package android.util;
                    public final class Log {
                        public static int d(String tag, String message) {
                            System.out.println(tag + ": " + message);
                            return 0;
                        }
                    }
                    """);
            int result = ToolProvider.getSystemJavaCompiler().run(null, null, null,
                    "--release", "17", "-d", runtime.toString(), logger.toString());
            if (result != 0) throw new AssertionError("JVM logger compilation failed: " + result);
            String[] classpath = System.getProperty("java.class.path").split(File.pathSeparator);
            URL[] urls = new URL[classpath.length + 1];
            urls[0] = runtime.toUri().toURL();
            for (int index = 0; index < classpath.length; index++) {
                urls[index + 1] = Path.of(classpath[index]).toUri().toURL();
            }
            try (var loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
                loader.loadClass(AndroidGameContentTest.class.getName()).getMethod("main", String[].class)
                        .invoke(null, (Object) new String[] {"storage"});
            }
        } finally {
            try (var files = Files.walk(runtime)) {
                for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }
}
