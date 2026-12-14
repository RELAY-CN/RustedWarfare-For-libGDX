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

/**
 * 在兼容 Java 8 的外层 JAR 中准备运行环境，另启 JVM 运行需要 Java 17 或更高版本的游戏。
 *
 * <p>运行包与原生库按外层 JAR 的指纹缓存。内置 Java 独立放在游戏目录，由安装标记决定能否复用。</p>
 */
public final class Launcher {
    /** 引导过程只使用当前进程的环境和外层 JAR。 */
    private Launcher() {}

    /**
     * 按清单选择系统或内置 Java，持有缓存锁时解包当前平台的运行文件。
     *
     * <p>子进程继承标准输入输出。引导程序在正常等待结束后以子进程的退出码终止，
     * 在提前关闭时请求终止仍在运行的子进程。</p>
     *
     * @param args 原样追加到游戏主类之后的命令行参数
     * @throws Exception 获取引导包、准备运行文件、启动或等待子进程失败
     */
    public static void main(String[] args) throws Exception {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path jar = Paths.get(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        String fingerprint = digest(jar);
        String cacheHome = System.getenv(windows ? "LOCALAPPDATA" : "XDG_CACHE_HOME");
        Path cache = Paths.get(cacheHome != null ? cacheHome : Paths.get(System.getProperty("user.home"), ".cache").toString(),
                "RustedWarfare-LWJGL3", fingerprint);
        Files.createDirectories(cache);
        Path payload = cache.resolve("game-runtime.jar");
        Path java;
        String target;
        try (JarFile bundle = new JarFile(jar.toFile())) {
            target = bundle.getManifest().getMainAttributes().getValue("RW-Target");
            if (target == null || !target.startsWith(windows ? "windows-" : "linux-")
                    || (!windows && !System.getProperty("os.name").startsWith("Linux"))) {
                throw new IOException("Cannot run " + target + " on " + System.getProperty("os.name"));
            }
            String jreHash = bundle.getManifest().getMainAttributes().getValue("RW-JRE-SHA256");
            java = jreHash == null ? systemJava(jar.getParent(), windows ? "java.exe" : "java")
                    : installJava(bundle, jar.getParent(), jreHash);
        }
        String nativePrefix = "natives/" + target + "/";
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
                        if (entry.getName().startsWith(nativePrefix) && !entry.isDirectory()) {
                            String name = entry.getName().substring(nativePrefix.length());
                            copy(runtime.getInputStream(entry), safeResolve(cache.resolve("natives"), name));
                        }
                    }
                }
                Files.write(cache.resolve("ready"), fingerprint.getBytes(StandardCharsets.UTF_8));
            }
        }
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.add("--enable-native-access=ALL-UNNAMED");
        command.add("-Xms128m");
        command.add("-Xmx" + System.getProperty("rw.heap", target.endsWith("-x86") ? "768m" : "2048m"));
        command.add("-XX:+UseG1GC");
        command.add("-Dfile.encoding=UTF-8");
        command.add("-Djava.net.preferIPv4Stack=true");
        command.add("-Djava.library.path=" + cache.resolve("natives"));
        command.add("-Drw.nativeDir=" + cache.resolve("natives"));
        command.add("-Drw.target=" + target);
        // 堆大小和 DLL 路径已单独设置，其他 rw.* 属性传给游戏进程。
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.startsWith("rw.") && !key.equals("rw.nativeDir") && !key.equals("rw.heap") && !key.equals("rw.target")) {
                command.add("-D" + key + "=" + System.getProperty(key));
            }
        }
        command.add("-cp");
        command.add(payload.toString());
        command.add("com.corrodinggames.rts.java.Main");
        Collections.addAll(command, args);
        ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
        String searchPath = windows ? "PATH" : "LD_LIBRARY_PATH";
        String previous = builder.environment().get(searchPath);
        builder.environment().put(searchPath, cache.resolve("natives") + (previous == null ? "" : File.pathSeparator + previous));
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

    /**
     * 依次查找当前 JVM、{@code JAVA_HOME} 和 {@code PATH} 中的外部 Java，不探测其版本和架构。
     *
     * @param gameDir 用来排除随游戏分发的 JVM 的目录
     * @param executable 当前平台的 Java 程序名
     * @return 首个通过路径检查的候选程序
     * @throws IOException 无法解析路径或找不到合适的候选文件
     */
    private static Path systemJava(Path gameDir, String executable) throws IOException {
        Path current = Paths.get(System.getProperty("java.home"), "bin", executable);
        if (isExternalJava(current, gameDir)) {
            return current;
        }
        // 原版 EXE 会用游戏的 JVM 启动引导层。游戏进程另从系统环境选 Java。
        String home = System.getenv("JAVA_HOME");
        if (home != null && !home.isEmpty()) {
            Path java = Paths.get(home, "bin", executable);
            if (isExternalJava(java, gameDir)) {
                return java;
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String directory : path.split(File.pathSeparator)) {
                if (directory.isEmpty()) {
                    continue;
                }
                Path java = Paths.get(directory.replace("\"", ""), executable);
                if (java.isAbsolute() && isExternalJava(java, gameDir)) {
                    return java;
                }
            }
        }
        throw new IOException("Set JAVA_HOME to a system JDK/JRE 17 or newer for this architecture, or add it to PATH.");
    }

    /**
     * 按真实路径判断候选程序是否位于已知的游戏 JVM 目录之外。
     *
     * @param java 候选 Java 程序路径
     * @param gameDir 游戏安装目录
     * @return 仅当候选为普通文件且未落入已知的内置 JVM 目录时返回真
     * @throws IOException 无法取得文件或目录的真实路径
     */
    private static boolean isExternalJava(Path java, Path gameDir) throws IOException {
        if (!Files.isRegularFile(java)) {
            return false;
        }
        Path executable = java.toRealPath();
        for (String name : new String[]{"jvm", "jvm64", "jvm-linux", "jvm_17"}) {
            Path bundled = gameDir.resolve(name);
            if (Files.isDirectory(bundled) && executable.startsWith(bundled.toRealPath())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 在安装锁内复用已就绪的 Java 或重新解压同一版本，保留无法识别的已有安装。
     *
     * @param bundle 由调用方持有并关闭的外层 JAR
     * @param gameDir 存放独立 {@code jvm_17} 目录的游戏目录
     * @param hash 清单中的 JRE 标识，用于比对安装标记
     * @return 就绪的 {@code bin/java.exe} 路径
     * @throws IOException 目录不可用、有其他安装、缺少运行文件或解压失败
     */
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

    /**
     * 精确比较安装标记中的 ASCII 文本，不去除空白。
     *
     * @param marker 安装中或就绪标记
     * @param hash 清单中的期望值
     * @return 标记本身为普通文件且内容一致时返回真
     * @throws IOException 读取标记内容失败
     */
    private static boolean matches(Path marker, String hash) throws IOException {
        return Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                && hash.equals(new String(Files.readAllBytes(marker), StandardCharsets.US_ASCII));
    }

    /**
     * 去掉 JRE 归档中的首层目录后写入安装目录，跳过目录项和顶层单文件。
     *
     * @param source JRE 的 ZIP 流，由本方法关闭
     * @param root Java 安装根目录
     * @throws IOException 条目路径越界或解压、写入失败
     */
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

    /**
     * 以路径分量检查归一化后的条目位置，此处不访问文件系统或解析符号链接。
     *
     * @param root 预期的解压根目录
     * @param name 去掉归档前缀后的条目名
     * @return 归一化后的目标路径
     * @throws IOException 目标路径超出根目录
     */
    private static Path safeResolve(Path root, String name) throws IOException {
        Path target = root.resolve(name).normalize();
        if (!target.startsWith(root.normalize())) {
            throw new IOException("Invalid archive path: " + name);
        }
        return target;
    }

    /**
     * 先创建父目录，再打开输出文件并覆盖其内容。
     *
     * @param source 归档条目流，父目录准备成功后由本方法接管并关闭
     * @param target 缓存中的运行包或原生库路径
     * @throws IOException 创建目录或复制条目失败
     */
    private static void copy(InputStream source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (InputStream in = source; OutputStream out = Files.newOutputStream(target)) {
            transfer(in, out);
        }
    }

    /**
     * 从当前位置复制至输入结束，流的关闭由调用方负责，以便继续读取后续 ZIP 条目。
     *
     * @param in 输入流或当前 ZIP 条目
     * @param out 接收数据的输出流
     * @throws IOException 读写数据失败
     */
    private static void transfer(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        int count;
        while ((count = in.read(buffer)) != -1) {
            out.write(buffer, 0, count);
        }
    }

    /**
     * 计算整个引导包的缓存目录名，包内容变化时使用独立目录。
     *
     * @param path 外层 JAR 的文件路径
     * @return 64 位小写十六进制 SHA-256 摘要
     * @throws Exception 无法取得摘要算法或读取引导包
     */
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
