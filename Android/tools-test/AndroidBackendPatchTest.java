import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** 执行真实后端的移除方法，证明仅释放目标对象且连续切曲不累积。 */
public final class AndroidBackendPatchTest {
    public static void main(String[] args) throws Exception {
        byte[] original;
        try (var jar = new JarFile(args[0])) {
            try (var input = jar.getInputStream(jar.getJarEntry(
                    "com/badlogic/gdx/backends/android/DefaultAndroidAudio.class"))) {
                original = input.readAllBytes();
            }
        }
        byte[] patched = PatchAndroidBackend.patchAudio(original);
        assertCount(1001, executeRemoval(original));
        assertCount(1, executeRemoval(patched));
        try {
            PatchAndroidBackend.patchAudio(patched);
            throw new AssertionError("Already-fixed input must be rejected");
        } catch (IllegalStateException expected) { }
        Path invalidOutput = Path.of(args[2]);
        try {
            PatchAndroidBackend.main(new String[] {args[1], invalidOutput.toString()});
            throw new AssertionError("Already-patched backend must be rejected");
        } catch (IllegalStateException expected) {
            if (Files.exists(invalidOutput)) throw new AssertionError("Failed output survived");
        }
        executeLifecycle(invalidOutput.getParent().resolve("lifecycle-probe"));
        System.out.println("Android backend regression: original leaked 1000, fixed retained only live music; incompatible input rejected");
    }

    /** 仅替换 Android 平台边界；执行构建产物里的真实 Kotlin 生命周期入口。 */
    private static void executeLifecycle(Path output) throws Exception {
        String backend = "com/badlogic/gdx/backends/android/";
        Map<String, String> sources = Map.of(
            "android/view/View.java", "package android.view; public class View {}",
            "android/opengl/GLSurfaceView.java", """
                package android.opengl;
                public class GLSurfaceView extends android.view.View {
                    public int queued; public boolean stalled; public Runnable pending;
                    public void queueEvent(Runnable task) {
                        queued++; pending = task;
                        if (!stalled) {
                            Thread thread = new Thread(task, "lifecycle-test-gl");
                            thread.setDaemon(true); thread.start();
                        }
                    }
                }
                """,
            backend + "AndroidApplicationBase.java", """
                package com.badlogic.gdx.backends.android;
                public interface AndroidApplicationBase {
                    com.badlogic.gdx.utils.SnapshotArray<com.badlogic.gdx.LifecycleListener> getLifecycleListeners();
                    com.badlogic.gdx.ApplicationListener getApplicationListener();
                }
                """,
            backend + "AndroidApplication.java", """
                package com.badlogic.gdx.backends.android;
                public class AndroidApplication { public AndroidGraphics graphics; }
                """,
            backend + "AndroidGraphics.java", """
                package com.badlogic.gdx.backends.android;
                public class AndroidGraphics {
                    public Object synch = new Object();
                    public boolean running = true, pause = true, resume = true, destroy = true, created;
                    public java.util.concurrent.FutureTask<?> hostDisposalTask, hostPauseTask;
                    public AndroidApplicationBase app;
                    public android.opengl.GLSurfaceView view = new android.opengl.GLSurfaceView();
                    public int cleared;
                    public android.view.View getView() { return view; }
                    public void clearManagedCaches() { cleared++; }
                }
                """);
        Files.createDirectories(output);
        var arguments = new ArrayList<String>(List.of("-classpath", System.getProperty("java.class.path"),
                "-d", output.toString(), "-encoding", "UTF-8", "--release", "17"));
        for (var source : sources.entrySet()) {
            Path file = output.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            arguments.add(file.toString());
        }
        assertCount(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
        try (var loader = new URLClassLoader(new java.net.URL[] {output.toUri().toURL()},
                AndroidBackendPatchTest.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if (!name.startsWith("android.") && !name.startsWith("com.badlogic.gdx.backends.android."))
                        return super.loadClass(name, resolve);
                    Class<?> type = findLoadedClass(name);
                    if (type == null && name.startsWith("com.badlogic.gdx.backends.android.AndroidHostLifecycle")) {
                        try (var input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                            byte[] code = input.readAllBytes();
                            type = defineClass(name, code, 0, code.length);
                        } catch (java.io.IOException failure) { throw new ClassNotFoundException(name, failure); }
                    }
                    if (type == null) type = findClass(name);
                    if (resolve) resolveClass(type);
                    return type;
                }
            }
        }) {
            Class<?> graphicsType = loader.loadClass("com.badlogic.gdx.backends.android.AndroidGraphics");
            Class<?> lifecycle = loader.loadClass("com.badlogic.gdx.backends.android.AndroidHostLifecycle");
            Method destroy = lifecycle.getMethod("destroy", graphicsType);
            Method pause = lifecycle.getMethod("pause", graphicsType);
            Class<?> activityType = loader.loadClass("com.badlogic.gdx.backends.android.AndroidApplication");
            lifecycle.getMethod("destroyPaused", activityType).invoke(lifecycle.getField("INSTANCE").get(null),
                    activityType.getConstructor().newInstance());
            for (int scenario = 0; scenario < 3; scenario++) {
                boolean created = scenario != 0;
                boolean failing = scenario != 2;
                var callbacks = new ArrayList<String>();
                Object graphics = graphicsType.getConstructor().newInstance();
                graphicsType.getField("created").setBoolean(graphics, created);
                var listeners = new com.badlogic.gdx.utils.SnapshotArray<com.badlogic.gdx.LifecycleListener>(
                        com.badlogic.gdx.LifecycleListener.class);
                RuntimeException originalFailure = new IllegalStateException("audio failure");
                listeners.add(new com.badlogic.gdx.LifecycleListener() {
                    public void pause() { throw new AssertionError("Unexpected pause"); }
                    public void resume() { throw new AssertionError("Unexpected resume"); }
                    public void dispose() {
                        callbacks.add(Thread.currentThread().getName());
                        if (failing) throw originalFailure;
                    }
                });
                listeners.add(new com.badlogic.gdx.LifecycleListener() {
                    public void pause() { throw new AssertionError("Unexpected pause"); }
                    public void resume() { throw new AssertionError("Unexpected resume"); }
                    public void dispose() { callbacks.add("listener"); }
                });
                var application = new com.badlogic.gdx.ApplicationAdapter() {
                    @Override public void dispose() { callbacks.add("application"); }
                };
                Class<?> applicationType = loader.loadClass("com.badlogic.gdx.backends.android.AndroidApplicationBase");
                graphicsType.getField("app").set(graphics, java.lang.reflect.Proxy.newProxyInstance(loader,
                        new Class<?>[] {applicationType}, (proxy, method, args) ->
                                method.getName().equals("getLifecycleListeners") ? listeners : application));
                for (int attempt = 0; attempt < 2; attempt++) {
                    try {
                        destroy.invoke(null, graphics);
                        if (failing) throw new AssertionError("Failure must propagate");
                    }
                    catch (InvocationTargetException failure) {
                        if (failure.getCause() != originalFailure) throw failure;
                    }
                }
                List<String> expected = created ? List.of("lifecycle-test-gl", "listener", "application")
                        : List.of("lifecycle-test-gl", "listener");
                if (!expected.equals(callbacks)) throw new AssertionError(callbacks.toString());
                assertCount(1, graphicsType.getField("cleared").getInt(graphics));
                Object view = graphicsType.getField("view").get(graphics);
                assertCount(1, view.getClass().getField("queued").getInt(view));
                for (String flag : List.of("running", "pause", "resume", "destroy"))
                    if (graphicsType.getField(flag).getBoolean(graphics)) throw new AssertionError(flag);
            }
            for (boolean failing : List.of(false, true)) {
                Object paused = graphicsType.getConstructor().newInstance();
                graphicsType.getField("created").setBoolean(paused, true);
                var callbacks = new ArrayList<String>();
                RuntimeException pauseFailure = new IllegalStateException("pause failure");
                var listeners = new com.badlogic.gdx.utils.SnapshotArray<com.badlogic.gdx.LifecycleListener>(
                        com.badlogic.gdx.LifecycleListener.class);
                listeners.add(new com.badlogic.gdx.LifecycleListener() {
                    public void pause() {
                        callbacks.add(Thread.currentThread().getName());
                        if (failing) throw pauseFailure;
                    }
                    public void resume() { throw new AssertionError("Unexpected resume"); }
                    public void dispose() { throw new AssertionError("Pause must not dispose"); }
                });
                var application = new com.badlogic.gdx.ApplicationAdapter() {
                    @Override public void pause() { callbacks.add("application"); }
                };
                Class<?> applicationType = loader.loadClass("com.badlogic.gdx.backends.android.AndroidApplicationBase");
                graphicsType.getField("app").set(paused, java.lang.reflect.Proxy.newProxyInstance(loader,
                        new Class<?>[] {applicationType}, (proxy, method, args) ->
                                method.getName().equals("getLifecycleListeners") ? listeners : application));
                for (int cycle = 0; cycle < 2; cycle++) {
                    // 复现真实 resume 的 running 标志；同一次 pause 重入只回调一次。
                    graphicsType.getField("running").setBoolean(paused, true);
                    for (int attempt = 0; attempt < 2; attempt++) {
                        try {
                            pause.invoke(null, paused);
                            if (failing) throw new AssertionError("Pause failure must propagate");
                        } catch (InvocationTargetException failure) {
                            if (failure.getCause() != pauseFailure) throw failure;
                        }
                    }
                    if (!List.of("lifecycle-test-gl", "application").equals(callbacks))
                        throw new AssertionError(callbacks.toString());
                    callbacks.clear();
                    assertCount(0, graphicsType.getField("cleared").getInt(paused));
                    for (String flag : List.of("running", "pause", "resume"))
                        if (graphicsType.getField(flag).getBoolean(paused)) throw new AssertionError(flag);
                }
            }
            Object graphics = graphicsType.getConstructor().newInstance();
            Object view = graphicsType.getField("view").get(graphics);
            view.getClass().getField("stalled").setBoolean(view, true);
            long start = System.nanoTime();
            try { destroy.invoke(null, graphics); throw new AssertionError("Expected timeout"); }
            catch (InvocationTargetException failure) {
                if (!(failure.getCause() instanceof IllegalStateException)
                        || !(failure.getCause().getCause() instanceof java.util.concurrent.TimeoutException)) throw failure;
            }
            if (System.nanoTime() - start > java.util.concurrent.TimeUnit.SECONDS.toNanos(6))
                throw new AssertionError("Disposal exceeded bounded wait");
            ((Runnable) view.getClass().getField("pending").get(view)).run();
            assertCount(0, graphicsType.getField("cleared").getInt(graphics));
        }
        System.out.println("Android lifecycle: pause/resume cycles, GL thread, pre-create, failure continuation, deduplication and timeout passed");
    }

    private static void assertCount(int expected, int actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    private static int executeRemoval(byte[] bytes) throws Exception {
        var original = new ClassNode();
        new ClassReader(bytes).accept(original, 0);
        MethodNode removal = original.methods.stream().filter(it -> it.name.equals("notifyMusicDisposed"))
                .findFirst().orElseThrow();
        removal.desc = "(Ljava/lang/Object;)V";
        removal.localVariables.clear();
        for (var instruction : removal.instructions) {
            if (instruction instanceof FieldInsnNode field && field.owner.equals(original.name))
                field.owner = "AudioDisposalProbe";
        }
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "AudioDisposalProbe", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC, "musics", "Ljava/util/List;", null, null).visitEnd();
        var constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        removal.accept(writer);
        writer.visitEnd();
        Class<?> probe = new ClassLoader() {
            Class<?> define() {
                byte[] code = writer.toByteArray();
                return defineClass("AudioDisposalProbe", code, 0, code.length);
            }
        }.define();
        Object audio = probe.getConstructor().newInstance();
        List<Object> music = new ArrayList<>();
        Object live = new Object();
        music.add(live);
        probe.getField("musics").set(audio, music);
        Method dispose = probe.getMethod("notifyMusicDisposed", Object.class);
        for (int index = 0; index < 1000; index++) {
            Object track = new Object();
            music.add(track);
            dispose.invoke(audio, track);
        }
        if (!music.contains(live)) throw new AssertionError("Live track was removed");
        return music.size();
    }
}
