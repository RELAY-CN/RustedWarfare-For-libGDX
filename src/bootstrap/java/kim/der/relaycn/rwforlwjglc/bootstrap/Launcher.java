package kim.der.relaycn.rwforlwjglc.bootstrap;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class Launcher {
    private static final String NATIVE_PREFIX = "natives/windows-x64/";

    private Launcher() {}

    public static void main(String[] args) throws Exception {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            throw new IllegalStateException("This build includes the Windows x64 Java 17 runtime.");
        }
        Path jar = Paths.get(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        String fingerprint = digest(jar);
        String localAppData = System.getenv("LOCALAPPDATA");
        Path cache = Paths.get(localAppData != null ? localAppData : System.getProperty("java.io.tmpdir"),
                "RustedWarfare-LWJGL3", fingerprint);
        Files.createDirectories(cache);
        Path java;
        try (JarFile bundle = new JarFile(jar.toFile())) {
            String hash = bundle.getManifest().getMainAttributes().getValue("RW-JRE-SHA256");
            java = installJava(bundle, jar.getParent(), hash);
        }
        Path payload = cache.resolve("game-runtime.jar");
        // 同一版本的两个启动器共用缓存，拿到锁后再检查解压标记。
        try (FileChannel lockChannel = FileChannel.open(cache.resolve("install.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock lock = lockChannel.lock()) {
            if (!Files.isRegularFile(cache.resolve("ready"))) {
                try (JarFile bundle = new JarFile(jar.toFile())) {
                    copy(bundle.getInputStream(bundle.getJarEntry("runtime/game-runtime.jar")), payload);
                }
                try (JarFile runtime = new JarFile(payload.toFile())) {
                    Enumeration<JarEntry> entries = runtime.entries();
                    while (entries.hasMoreElements()) {
                        JarEntry entry = entries.nextElement();
                        if (entry.getName().startsWith(NATIVE_PREFIX) && !entry.isDirectory()) {
                            String name = entry.getName().substring(NATIVE_PREFIX.length());
                            copy(runtime.getInputStream(entry), safeResolve(cache.resolve("natives"), name));
                        }
                    }
                }
                Files.write(cache.resolve("ready"), fingerprint.getBytes(StandardCharsets.UTF_8));
            }
        }
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.add("-Xms128m");
        command.add("-Xmx" + System.getProperty("rw.heap", "2048m"));
        command.add("-XX:+UseG1GC");
        command.add("-Dfile.encoding=UTF-8");
        command.add("-Djava.net.preferIPv4Stack=true");
        command.add("-Djava.library.path=" + cache.resolve("natives"));
        command.add("-Drw.nativeDir=" + cache.resolve("natives"));
        // 堆大小和 DLL 路径已单独设置，其他 rw.* 属性传给游戏进程。
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.startsWith("rw.") && !key.equals("rw.nativeDir") && !key.equals("rw.heap")) {
                command.add("-D" + key + "=" + System.getProperty(key));
            }
        }
        command.add("-cp");
        command.add(payload.toString());
        command.add("com.corrodinggames.rts.java.Main");
        Collections.addAll(command, args);
        ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
        String path = cache.resolve("natives") + File.pathSeparator + builder.environment().get("PATH");
        builder.environment().put("PATH", path);
        final Process game = builder.start();
        Thread shutdown = new Thread(() -> {
            if (game.isAlive()) {
                game.destroy();
            }
        }, "game-launcher-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdown);
        int exit = game.waitFor();
        Runtime.getRuntime().removeShutdownHook(shutdown);
        System.exit(exit);
    }

    private static Path installJava(JarFile bundle, Path gameDir, String hash) throws IOException {
        Path root = gameDir.resolve("jvm_17");
        Files.createDirectories(root);
        if (!root.toRealPath().equals(root)) {
            throw new IOException("Expected a local JVM directory, found a link: " + root);
        }
        Path executable = root.resolve("bin/java.exe");
        Path ready = root.resolve(".rw-ready");
        Path installing = root.resolve(".rw-installing");
        Path lockFile = root.resolve(".rw-install.lock");
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            if (matches(ready, hash) && Files.isRegularFile(executable)) {
                return executable;
            }
            // 中断的解压可在原地继续。已有的其他 Java 安装交给用户决定是否换掉。
            if (!matches(installing, hash) && !matches(ready, hash)) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(root)) {
                    for (Path file : files) {
                        if (!file.equals(lockFile)) {
                            throw new IOException("Move the existing JVM directory before installing: " + root);
                        }
                    }
                }
            }
            Files.write(installing, hash.getBytes(StandardCharsets.US_ASCII));
            JarEntry archive = bundle.getJarEntry("runtime/java17.zip");
            if (archive == null) {
                throw new IOException("Missing bundled runtime/java17.zip");
            }
            unzipJre(bundle.getInputStream(archive), root);
            if (!Files.isRegularFile(executable)) {
                throw new IOException("Java 17 archive has no bin/java.exe");
            }
            Files.move(installing, ready, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return executable;
    }

    private static boolean matches(Path marker, String hash) throws IOException {
        return Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                && hash.equals(new String(Files.readAllBytes(marker), StandardCharsets.US_ASCII));
    }

    private static void unzipJre(InputStream source, Path root) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(source))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                int slash = entry.getName().indexOf('/');
                if (slash < 0 || entry.isDirectory()) {
                    continue;
                }
                Path path = safeResolve(root, entry.getName().substring(slash + 1));
                Files.createDirectories(path.getParent());
                try (OutputStream output = Files.newOutputStream(path)) {
                    transfer(zip, output);
                }
            }
        }
    }

    private static Path safeResolve(Path root, String name) throws IOException {
        Path target = root.resolve(name).normalize();
        if (!target.startsWith(root.normalize())) {
            throw new IOException("Invalid archive path: " + name);
        }
        return target;
    }

    private static void copy(InputStream source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (InputStream in = source; OutputStream out = Files.newOutputStream(target)) {
            transfer(in, out);
        }
    }

    private static void transfer(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        int count;
        while ((count = in.read(buffer)) != -1) {
            out.write(buffer, 0, count);
        }
    }

    private static String digest(Path path) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = in.read(buffer)) != -1) {
                sha.update(buffer, 0, count);
            }
        }
        StringBuilder result = new StringBuilder();
        for (byte b : sha.digest()) {
            result.append(String.format(Locale.ROOT, "%02x", b & 255));
        }
        return result.toString();
    }
}
