import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

class RenameApkResources {
    private static final int STRING_POOL = 0x0001;
    private static final int RESOURCE_TABLE = 0x0002;
    private static final int XML_DOCUMENT = 0x0003;
    private static final int XML_START_ELEMENT = 0x0102;
    private static final int XML_END_ELEMENT = 0x0103;
    private static final int RESOURCE_PACKAGE = 0x0200;
    private static final int GAME_PACKAGE_ID = 0x7f;
    private static final int PACKAGE_NAME_BYTES = 256;
    private static final int STRING_VALUE = 0x03;
    private static final String ORIGINAL_ID = "com.corrodinggames.rts.zx";
    private static final String PROVIDER_CLASS = ".appFramework.GenericFileProvider";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    public static void main(String[] args) throws IOException {
        // 保留六参数入口，旧工具和临时路径位置由 Gradle 传入占位符。
        require(args.length == 6, "Expected six resource rename arguments");
        Path original = Path.of(args[1]);
        Path output = Path.of(args[3]).toAbsolutePath().normalize();
        String applicationId = args[4];
        String authority = args[5];
        require(applicationId.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
                && !authority.isBlank(), "Invalid application ID or provider authority");
        require(!Files.exists(output) || !Files.isSameFile(original, output), "Output must differ from input APK");

        byte[] manifest;
        byte[] resources;
        try (var apk = new ZipFile(original.toFile())) {
            manifest = patchManifest(readEntry(apk, "AndroidManifest.xml"), applicationId, authority);
            resources = patchResources(readEntry(apk, "resources.arsc"), applicationId);
        }

        Path directory = Files.createDirectories(output.getParent());
        Path pending = Files.createTempFile(directory, "renamed-resources-", ".apk");
        try {
            try (var apk = new ZipOutputStream(Files.newOutputStream(pending))) {
                writeEntry(apk, "AndroidManifest.xml", manifest);
                writeEntry(apk, "resources.arsc", resources);
            }
            Files.move(pending, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static byte[] readEntry(ZipFile apk, String name) throws IOException {
        ZipEntry entry = apk.getEntry(name);
        require(entry != null, "Missing APK entry " + name);
        try (var input = apk.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static void writeEntry(ZipOutputStream apk, String name, byte[] data) throws IOException {
        apk.putNextEntry(new ZipEntry(name));
        apk.write(data);
        apk.closeEntry();
    }

    private static byte[] patchResources(byte[] source, String applicationId) throws IOException {
        byte[] result = source.clone();
        ByteBuffer table = littleEndian(result);
        Chunk root = Chunk.read(table, 0, result.length);
        require(root.type == RESOURCE_TABLE && root.end == result.length && root.headerSize >= 12,
                "Invalid binary resource table");
        byte[] newName = applicationId.getBytes(StandardCharsets.UTF_16LE);
        require(newName.length < PACKAGE_NAME_BYTES, "Resource package name is too long");
        int packageCount = 0;
        int gamePackages = 0;
        for (int offset = root.body(); offset < root.end; ) {
            Chunk child = Chunk.read(table, offset, root.end);
            if (child.type == RESOURCE_PACKAGE) {
                require(child.headerSize >= 12 + PACKAGE_NAME_BYTES, "Invalid resource package header");
                packageCount++;
                if (table.getInt(offset + 8) == GAME_PACKAGE_ID) {
                    int nameStart = offset + 12;
                    byte[] expected = Arrays.copyOf(ORIGINAL_ID.getBytes(StandardCharsets.UTF_16LE), PACKAGE_NAME_BYTES);
                    require(Arrays.equals(result, nameStart, nameStart + PACKAGE_NAME_BYTES,
                            expected, 0, expected.length), "Unexpected original resource package name");
                    // 只改游戏包头的定长包名字段，各包及其子块继续沿用原字节。
                    Arrays.fill(result, nameStart, nameStart + PACKAGE_NAME_BYTES, (byte) 0);
                    System.arraycopy(newName, 0, result, nameStart, newName.length);
                    gamePackages++;
                }
            }
            offset = child.end;
        }
        require(packageCount == table.getInt(8) && gamePackages == 1, "Unexpected resource package count");
        return result;
    }

    private static byte[] patchManifest(byte[] source, String applicationId, String authority) throws IOException {
        byte[] nodes = source.clone();
        ByteBuffer xml = littleEndian(nodes);
        Chunk root = Chunk.read(xml, 0, nodes.length);
        require(root.type == XML_DOCUMENT && root.end == nodes.length, "Invalid binary Android manifest");
        Chunk pool = Chunk.read(xml, root.body(), root.end);
        require(pool.type == STRING_POOL && pool.headerSize >= 28
                && xml.getInt(pool.offset + 12) == 0 && xml.getInt(pool.offset + 16) == 0
                && xml.getInt(pool.offset + 24) == 0, "Expected an unstyled UTF-16 manifest string pool");
        int count = xml.getInt(pool.offset + 8);
        int stringsStart = xml.getInt(pool.offset + 20);
        require(stringsStart >= pool.headerSize && stringsStart <= pool.end - pool.offset
                && count >= 0 && count <= (stringsStart - pool.headerSize) / Integer.BYTES,
                "Invalid manifest string index");
        stringsStart += pool.offset;
        List<String> strings = readStrings(xml, pool, stringsStart, count);
        List<String> added = List.of(applicationId, authority, ORIGINAL_ID + PROVIDER_CLASS);

        var ancestors = new ArrayDeque<String>();
        int manifests = 0;
        int providers = 0;
        for (int offset = pool.end; offset < root.end; ) {
            Chunk node = Chunk.read(xml, offset, root.end);
            if (node.type == XML_START_ELEMENT || node.type == XML_END_ELEMENT) {
                require(node.headerSize >= 16 && node.end - node.body() >= 8, "Invalid manifest element");
                String element = stringAt(strings, xml.getInt(node.body() + 4));
                if (node.type == XML_END_ELEMENT) {
                    require(element.equals(ancestors.poll()), "Unbalanced manifest element " + element);
                } else {
                    boolean unqualified = xml.getInt(node.body()) == -1;
                    if (unqualified && ancestors.isEmpty() && element.equals("manifest")) {
                        patchAttribute(xml, node, strings, null, "package", ORIGINAL_ID, count);
                        manifests++;
                    }
                    if (unqualified && ancestors.size() == 2 && "application".equals(ancestors.peek())
                            && "manifest".equals(ancestors.peekLast()) && element.equals("provider")) {
                        patchAttribute(xml, node, strings, ANDROID, "authorities", ORIGINAL_ID + ".fileProvider", count + 1);
                        patchAttribute(xml, node, strings, ANDROID, "name", PROVIDER_CLASS, count + 2);
                        providers++;
                    }
                    ancestors.push(element);
                }
            }
            offset = node.end;
        }
        require(ancestors.isEmpty() && manifests == 1 && providers == 1, "Expected one manifest and one file provider");
        return appendStrings(nodes, pool, stringsStart, count, added);
    }

    private static List<String> readStrings(ByteBuffer xml, Chunk pool, int stringsStart, int count) throws IOException {
        var strings = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) {
            int relative = xml.getInt(pool.body() + i * Integer.BYTES);
            require(relative >= 0 && relative <= pool.end - stringsStart - 4, "Invalid manifest string offset");
            int start = stringsStart + relative;
            int length = u16(xml, start);
            start += Short.BYTES;
            if ((length & 0x8000) != 0) {
                length = ((length & 0x7fff) << 16) | u16(xml, start);
                start += Short.BYTES;
            }
            require(length <= (pool.end - start - 2) / 2 && pool.end - start >= 2
                    && u16(xml, start + length * 2) == 0, "Invalid manifest UTF-16 string");
            strings.add(new String(xml.array(), start, length * 2, StandardCharsets.UTF_16LE));
        }
        return strings;
    }

    private static String stringAt(List<String> strings, int index) throws IOException {
        require(index >= 0 && index < strings.size(), "Invalid manifest string reference " + index);
        return strings.get(index);
    }

    private static void patchAttribute(ByteBuffer xml, Chunk node, List<String> strings, String namespace,
                                       String name, String expected, int replacement) throws IOException {
        int body = node.body();
        require(node.end - body >= 20, "Invalid manifest start element");
        int start = u16(xml, body + 8);
        int stride = u16(xml, body + 10);
        int count = u16(xml, body + 12);
        require(start >= 20 && start <= node.end - body && stride >= 20
                && count <= (node.end - body - start) / stride, "Invalid manifest attribute list");
        int matches = 0;
        for (int i = 0; i < count; i++) {
            int attribute = body + start + i * stride;
            int namespaceIndex = xml.getInt(attribute);
            String uri = namespaceIndex == -1 ? null : stringAt(strings, namespaceIndex);
            if (Objects.equals(namespace, uri) && name.equals(stringAt(strings, xml.getInt(attribute + 4)))) {
                require(u16(xml, attribute + 12) == 8 && xml.get(attribute + 14) == 0
                        && xml.get(attribute + 15) == STRING_VALUE
                        && expected.equals(stringAt(strings, xml.getInt(attribute + 8)))
                        && expected.equals(stringAt(strings, xml.getInt(attribute + 16))),
                        "Unexpected value for manifest attribute " + name);
                xml.putInt(attribute + 8, replacement);
                xml.putInt(attribute + 16, replacement);
                matches++;
            }
        }
        require(matches == 1, "Expected one manifest attribute " + name);
    }

    private static byte[] appendStrings(byte[] nodes, Chunk pool, int stringsStart, int count,
                                        List<String> added) throws IOException {
        int indexEnd = pool.body() + count * Integer.BYTES;
        int indexBytes = added.size() * Integer.BYTES;
        int textBytes = 0;
        var encoded = new ArrayList<byte[]>(added.size());
        for (String text : added) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_16LE);
            require(bytes.length / 2 < 0x8000, "Manifest replacement string too long");
            encoded.add(bytes);
            textBytes += bytes.length + 2 * Short.BYTES;
        }
        int padding = (-(pool.end - pool.offset + indexBytes + textBytes)) & 3;
        int delta = indexBytes + textBytes + padding;
        ByteBuffer result = littleEndian(new byte[nodes.length + delta]);

        // 原索引与原字符串保持原值。资源映射和池以外的块按原顺序整体复制。
        result.put(nodes, 0, indexEnd);
        int relative = pool.end - stringsStart;
        for (byte[] text : encoded) {
            result.putInt(relative);
            relative += text.length + 2 * Short.BYTES;
        }
        result.put(nodes, indexEnd, pool.end - indexEnd);
        for (byte[] text : encoded) {
            result.putShort((short) (text.length / 2));
            result.put(text);
            result.putShort((short) 0);
        }
        result.position(result.position() + padding);
        result.put(nodes, pool.end, nodes.length - pool.end);
        result.putInt(4, result.capacity());
        result.putInt(pool.offset + 4, pool.end - pool.offset + delta);
        result.putInt(pool.offset + 8, count + added.size());
        result.putInt(pool.offset + 20, stringsStart - pool.offset + indexBytes);
        return result.array();
    }

    private static int u16(ByteBuffer buffer, int offset) {
        return Short.toUnsignedInt(buffer.getShort(offset));
    }

    private static ByteBuffer littleEndian(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void require(boolean condition, String message) throws IOException {
        if (!condition) {
            throw new IOException(message);
        }
    }

    private record Chunk(int type, int offset, int headerSize, int end) {
        int body() {
            return offset + headerSize;
        }

        static Chunk read(ByteBuffer data, int offset, int limit) throws IOException {
            require(offset >= 0 && limit - offset >= 8, "Truncated Android chunk header");
            int headerSize = u16(data, offset + 2);
            int size = data.getInt(offset + 4);
            require(headerSize >= 8 && size >= headerSize && size <= limit - offset, "Invalid Android chunk size");
            return new Chunk(u16(data, offset), offset, headerSize, offset + size);
        }
    }
}
