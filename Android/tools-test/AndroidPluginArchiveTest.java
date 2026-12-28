import kim.der.relaycn.rwgdx.host.AndroidPluginArchive;
import kim.der.relaycn.rwgdx.host.AndroidPluginNativeLibraries;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Set;
import java.util.zip.Adler32;
import kim.der.relaycn.rwframework.plugin.PluginDeclaration;
import kim.der.relaycn.rwframework.plugin.PluginDescriptor;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 调用生产入口验证导入失败保全、纯资源发现和按 ABI 解包。 */
public final class AndroidPluginArchiveTest {
    private static final String INDEX = "META-INF/services/kim.der.relaycn.rwframework.plugin.GamePlugin";

    public static void main(String[] args) throws Exception {
        if (args.length == 2) {
            try (var input = Files.newInputStream(Path.of(args[0]))) {
                AndroidPluginArchive.INSTANCE.install(input, Path.of(args[1]).toFile());
            }
            return;
        }
        Path root = Files.createTempDirectory("android-plugin-test-");
        try {
            byte[] apk = archive("sample.Entry", "lib/x86_64/libsample.so");
            var imported = AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(apk), root.toFile());
            check(imported.getDescriptor().getId().equals("sample.plugin"), "导入声明不一致");
            Path installed = root.resolve("sample.plugin.apk");
            check(Arrays.equals(apk, Files.readAllBytes(installed)), "保存APK内容变化");
            check(AndroidPluginArchive.INSTANCE.declarations(List.of(installed.toFile())).size() == 1,
                "声明发现不应加载不存在的入口类");
            byte[] brokenDex = dex(); brokenDex[40] = 0;
            fails(() -> AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(
                archive("sample.Entry", "lib/x86_64/libsample.so", brokenDex, manifest())), root.toFile()));
            fails(() -> AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(
                archive("sample.Entry", "lib/x86_64/libsample.so", dex(), new byte[] {2})), root.toFile()));
            var conflict = new PluginDeclaration(new PluginDescriptor("other.plugin", "1", 1, Set.of()),
                "other.Entry", Set.of("sample"), Set.of(), Set.of());
            fails(() -> AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(apk), root.toFile(), List.of(conflict)));
            var protocolConflict = new PluginDeclaration(new PluginDescriptor("other.plugin", "1", 1, Set.of()),
                "other.Entry", Set.of("other"), Set.of("legacy"), Set.of());
            fails(() -> AndroidPluginArchive.INSTANCE.validateDeclarations(List.of(protocolConflict)));
            check(Arrays.equals(apk, Files.readAllBytes(installed)), "结构或声明校验失败破坏旧插件");
            fails(() -> AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(new byte[] {1, 2}), root.toFile()));
            check(Arrays.equals(apk, Files.readAllBytes(installed)), "非法更新破坏旧插件");
            fails(() -> AndroidPluginArchive.INSTANCE.install(new InputStream() {
                @Override public int read() throws IOException { throw new IOException("expected read failure"); }
            }, root.toFile()));
            Thread.currentThread().interrupt();
            try {
                fails(() -> AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(apk), root.toFile()));
                check(Thread.currentThread().isInterrupted(), "中断标记丢失");
            } finally { Thread.interrupted(); }
            fails(() -> AndroidPluginArchive.INSTANCE.install(
                new ByteArrayInputStream(archive("sample.Entry\nsample.Other", "lib/x86_64/libsample.so")), root.toFile()));
            try (var files = Files.list(root)) {
                check(files.noneMatch(path -> path.toString().endsWith(".tmp")), "导入遗留临时文件");
            }
            Path libraries = root.resolve("libraries");
            var paths = AndroidPluginNativeLibraries.INSTANCE.prepare(List.of(installed.toFile()), libraries.toFile(),
                List.of("x86_64"));
            check(paths.size() == 1, "没有选中进程ABI");
            check(Arrays.equals(new byte[] {7, 8, 9}, Files.readAllBytes(Path.of(paths.get(0), "libsample.so"))),
                "压缩原生库提取内容不一致");
            check(paths.equals(AndroidPluginNativeLibraries.INSTANCE.prepare(List.of(installed.toFile()),
                libraries.toFile(), List.of("x86_64"))), "相同版本重复提取路径变化");
            checkRestart(installed, libraries);
            Path unsafe = Files.write(root.resolve("unsafe.apk"), archive("sample.Entry", "lib/x86_64/../escape.so"));
            fails(() -> AndroidPluginNativeLibraries.INSTANCE.prepare(List.of(unsafe.toFile()), libraries.toFile(),
                List.of("x86_64")));
            Path arm = Files.write(root.resolve("arm.apk"), archive("arm.Entry", "lib/arm64-v8a/libsample.so"));
            var builtin = new PluginDeclaration(new PluginDescriptor("builtin.plugin", "1", 1, Set.of()),
                "builtin.Entry", Set.of("builtin"), Set.of(), Set.of());
            var selection = AndroidPluginArchive.INSTANCE.resolve(List.of(List.of(arm.toFile())),
                "builtin", "legacy", List.of(builtin));
            check(selection.getCatalog().size() == 2, "设置页应能看到尚未加载的插件声明");
            var selectedArchives = selection.getArchives();
            check(selectedArchives.isEmpty(), "未选中 ARM 插件进入加载列表");
            check(AndroidPluginNativeLibraries.INSTANCE.prepare(selectedArchives, libraries.toFile(), List.of("x86_64")).isEmpty(),
                "未选中 ARM 插件阻挡内置 UI");
            fails(() -> AndroidPluginNativeLibraries.INSTANCE.prepare(List.of(installed.toFile(), arm.toFile()),
                libraries.toFile(), List.of("x86_64")));
            var dependency = new PluginDeclaration(new PluginDescriptor("dependency.plugin", "1", 1, Set.of()),
                "dependency.Entry", Set.of(), Set.of(), Set.of());
            var dependent = new PluginDeclaration(new PluginDescriptor("dependent.plugin", "1", 1, Set.of("dependency.plugin")),
                "dependent.Entry", Set.of("dependent"), Set.of(), Set.of());
            check(AndroidPluginArchive.INSTANCE.selected(List.of(dependent, dependency, builtin), "dependent", "legacy")
                .equals(Set.of("dependent.plugin", "dependency.plugin")), "未选择 requires 闭包或误选其他插件");
            fails(() -> AndroidPluginArchive.INSTANCE.selected(List.of(dependent), "dependent", "legacy"));
            var installedDuplicate = new PluginDeclaration(imported.getDescriptor(), "installed.Entry", Set.of("installed"), Set.of(), Set.of());
            fails(() -> AndroidPluginArchive.INSTANCE.selected(List.of(imported, installedDuplicate), "installed", "legacy"));
            byte[] largeDex = dex(48 * 1024 * 1024);
            Path large = Files.write(root.resolve("large-input.apk"), archive("large.Entry", "lib/x86_64/libsample.so", largeDex, manifest()));
            var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx32m", "-cp", System.getProperty("java.class.path"), AndroidPluginArchiveTest.class.getName(),
                large.toString(), root.resolve("large-import").toString()).inheritIO().start();
            check(process.waitFor() == 0, "48 MiB DEX 应在 32 MiB 堆中流式校验成功");
            var expanded = new ByteArrayOutputStream();
            try (var zip = new ZipOutputStream(expanded)) {
                for (int i = 1; i <= 6; i++) entry(zip, i == 1 ? "classes.dex" : "classes" + i + ".dex", largeDex);
                entry(zip, "AndroidManifest.xml", manifest());
            }
            fails(() -> AndroidPluginArchive.INSTANCE.install(new ByteArrayInputStream(expanded.toByteArray()), root.toFile()));
            check(Arrays.equals(apk, Files.readAllBytes(installed)), "累计解压超限破坏旧插件");
            System.out.println("PASS: plugin import, failure preservation, interruption, declarations and native extraction");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    path.toFile().setWritable(true);
                    Files.delete(path);
                }
            }
        }
    }

    private static void checkRestart(Path installed, Path libraries) throws IOException {
        var nativeLibraries = AndroidPluginNativeLibraries.INSTANCE;
        var abis = List.of("x86_64");
        var ui = List.of(installed.toFile());
        var owners = new java.util.HashSet<String>();
        kotlin.jvm.functions.Function1<List<String>, ClassLoader> create = paths -> {
            for (String path : paths) check(owners.add(path), "同一路径的 JNI 库被交给了不同的类加载器");
            return new ClassLoader() {};
        };
        var first = nativeLibraries.load(ui, libraries.toFile(), abis, create);
        check(first == nativeLibraries.load(ui, libraries.toFile(), abis, create), "崩溃返回后没有复用加载器");
        Path protocol = libraries.resolve("protocol.apk");
        Files.write(protocol, archive("one.Entry", "assets/config"));
        var pair = List.of(installed.toFile(), protocol.toFile());
        var second = nativeLibraries.load(pair, libraries.toFile(), abis, create);
        check(first != second, "切换协议后仍在使用旧的 DEX 集合");
        Files.write(protocol, archive("two.Entry", "assets/config"));
        check(second != nativeLibraries.load(pair, libraries.toFile(), abis, create), "同路径更新纯 DEX 依赖未生效");
        check(first == nativeLibraries.load(ui, libraries.toFile(), abis, create), "切回原协议丢失了 JNI 所有者");
        var dexOnly = List.of(protocol.toFile());
        check(nativeLibraries.load(dexOnly, libraries.toFile(), abis, create) !=
            nativeLibraries.load(dexOnly, libraries.toFile(), abis, create), "纯 DEX 插件不应随进程常驻");
    }

    private static byte[] archive(String entries, String library) throws IOException {
        return archive(entries, library, dex(), manifest());
    }

    private static byte[] archive(String entries, String library, byte[] dex, byte[] manifest) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            entry(zip, "classes.dex", dex);
            entry(zip, "AndroidManifest.xml", manifest);
            entry(zip, INDEX, entries.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for (String name : entries.split("\n")) {
                String properties = "id=sample.plugin\nversion=1\napiVersion=1\nentryPoint=" + name + "\nuiIds=sample\n";
                entry(zip, "META-INF/rw-plugins/" + name + ".properties",
                    properties.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            entry(zip, library, new byte[] {7, 8, 9});
        }
        return bytes.toByteArray();
    }

    /** 合法空 DEX：头部、map_list、SHA-1 与 Adler32 均按 DEX 035 布局生成。 */
    private static byte[] dex() {
        return dex(140);
    }

    private static byte[] dex(int length) {
        ByteBuffer data = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        data.put(new byte[] {'d', 'e', 'x', '\n', '0', '3', '5', 0});
        data.putInt(32, length); data.putInt(36, 112); data.putInt(40, 0x12345678);
        data.putInt(52, 112); data.putInt(104, length - 112); data.putInt(108, 112);
        data.position(112); data.putInt(2);
        data.putShort((short) 0).putShort((short) 0).putInt(1).putInt(0);
        data.putShort((short) 0x1000).putShort((short) 0).putInt(1).putInt(112);
        byte[] bytes = data.array();
        try {
            var digest = MessageDigest.getInstance("SHA-1"); digest.update(bytes, 32, bytes.length - 32);
            System.arraycopy(digest.digest(), 0, bytes, 12, 20);
        }
        catch (java.security.NoSuchAlgorithmException failure) { throw new AssertionError(failure); }
        Adler32 checksum = new Adler32(); checksum.update(bytes, 12, bytes.length - 12);
        data.putInt(8, (int) checksum.getValue());
        return bytes;
    }

    /** 二进制 XML 包含 UTF-8 字符池和带 package 属性的 manifest 根节点。 */
    private static byte[] manifest() {
        String[] strings = {"manifest", "package", "sample.plugin"};
        ByteBuffer data = ByteBuffer.allocate(168).order(ByteOrder.LITTLE_ENDIAN);
        data.putShort((short) 3).putShort((short) 8).putInt(168);
        data.putShort((short) 1).putShort((short) 28).putInt(80).putInt(3).putInt(0).putInt(0x100).putInt(40).putInt(0);
        int offset = 0;
        for (String value : strings) { data.putInt(offset); offset += value.length() + 3; }
        for (String value : strings) { data.put((byte) value.length()).put((byte) value.length()).put(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)).put((byte) 0); }
        data.position(88);
        data.putShort((short) 0x102).putShort((short) 16).putInt(56).putInt(1).putInt(-1);
        data.putInt(-1).putInt(0).putShort((short) 20).putShort((short) 20).putShort((short) 1)
            .putShort((short) 0).putShort((short) 0).putShort((short) 0);
        data.putInt(-1).putInt(1).putInt(2).putShort((short) 8).put((byte) 0).put((byte) 3).putInt(2);
        data.putShort((short) 0x103).putShort((short) 16).putInt(24).putInt(1).putInt(-1).putInt(-1).putInt(0);
        return data.array();
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(bytes); zip.closeEntry();
    }

    private static void fails(Checked action) throws Exception {
        try { action.run(); } catch (Exception expected) { return; }
        throw new AssertionError("应拒绝无效输入");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private interface Checked { void run() throws Exception; }
}
