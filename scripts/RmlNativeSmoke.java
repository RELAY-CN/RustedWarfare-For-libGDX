import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** 实际创建、绘制、释放随包 JNI context，并验证句柄生命周期。 */
class RmlNativeSmoke {
    public static void main(String[] args) throws Exception {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        AutoCloseable plugins = null;
        if (args.length > 0 && args[0].equals("--nested")) {
            Object owner = Class.forName("kim.der.relaycn.rwgdx.host.DesktopPluginLoader")
                .getConstructor(java.util.List.class).newInstance(java.util.List.of());
            plugins = (AutoCloseable) owner;
            loader = (ClassLoader) owner.getClass().getMethod("getLoader").invoke(owner);
        }
        try { verify(loader); } finally { if (plugins != null) plugins.close(); }
    }

    private static void verify(ClassLoader loader) throws Exception {
        // 七个平台共用这两份文档，合包前就定位漏包或检出时引入的 CRLF。
        for (String path : java.util.List.of("rw-mobile/menu.rml", "rw-mobile/menu.rcss")) {
            try (var resource = loader.getResourceAsStream(path)) {
                if (resource == null) {
                    throw new AssertionError("Missing RmlUi resource: " + path);
                }
                String text = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
                if (text.isBlank() || text.contains("\r")) {
                    throw new AssertionError("Expected non-empty RmlUi text with LF line endings: " + path);
                }
            }
        }
        Path font = java.util.stream.Stream.of(System.getProperty("rw.smoke.font", ""),
            "C:/Windows/Fonts/arial.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf", "/System/Library/Fonts/Supplemental/Arial.ttf")
            .filter(value -> !value.isEmpty()).map(Path::of).filter(Files::isRegularFile).findFirst()
            .orElseThrow(() -> new IllegalStateException("Set -Drw.smoke.font to a TrueType font"));
        Class<?> nativeType = Class.forName("kim.der.relaycn.rwgdx.rmlui.RmlNative", true, loader);
        Class<?> callbacks = Class.forName("kim.der.relaycn.rwgdx.rmlui.RmlCallbacks", true, loader);
        var loadFont = nativeType.getMethod("loadFontFace", long.class, String.class, String.class,
            String.class, int.class, boolean.class);
        byte[] fontBytes = Files.readAllBytes(font);
        Set<Long> geometry = new HashSet<>(), textures = new HashSet<>();
        long[] next = {1};
        boolean[] drewGlyphs = {false};
        String document = "<rml><head><style>body{font-family:'Smoke';font-size:20px;}"
            + "#box{background-color:#176b49;width:120px;height:60px;}</style></head>"
            + "<body><div id='box'>Native smoke</div></body></rml>";
        Object bridge = Proxy.newProxyInstance(loader, new Class<?>[]{callbacks}, (proxy, method, values) -> {
            return switch (method.getName()) {
                case "compileGeometry" -> { long id = next[0]++; geometry.add(id); yield id; }
                case "generateTexture" -> { long id = next[0]++; textures.add(id); yield id; }
                case "renderGeometry" -> {
                    if (!geometry.contains((Long) values[0])) {
                        throw new AssertionError("Unknown geometry");
                    }
                    // 文档只有文字使用纹理，背景色绘制不能代替字形绘制。
                    long texture = (Long) values[3];
                    if (texture != 0) {
                        if (!textures.contains(texture)) {
                            throw new AssertionError("Unknown texture");
                        }
                        drewGlyphs[0] = true;
                    }
                    yield null;
                }
                case "releaseGeometry" -> {
                    if (!geometry.remove((Long) values[0])) throw new AssertionError("Geometry released twice"); yield null;
                }
                case "releaseTexture" -> {
                    if (!textures.remove((Long) values[0])) throw new AssertionError("Texture released twice"); yield null;
                }
                case "readFile" -> switch ((String) values[0]) {
                    case "smoke.ttf" -> fontBytes;
                    case "smoke.rml" -> document.getBytes(StandardCharsets.UTF_8);
                    default -> throw new AssertionError("Unexpected file request: " + values[0]);
                };
                case "loadTexture" -> throw new AssertionError("Unexpected image request: " + values[0]);
                case "log" -> { System.out.println("RmlUi: " + values[1]); yield null; }
                case "enableScissor", "setScissor", "setTransform", "onAction", "keyboard" -> null;
                default -> throw new AssertionError(method.getName());
            };
        });
        long handle = (Long) nativeType.getMethod("create", callbacks, byte[].class, int.class, int.class, float.class)
            .invoke(null, bridge, fontBytes, 640, 480, 1f);
        try {
            // 桌面文档还会通过文件回调注册字体，需实际调用随包库来验证 JNI 配套。
            loadFont.invoke(null, handle, "smoke.ttf", "Smoke", "normal", 400, false);
            nativeType.getMethod("loadDocumentPath", long.class, String.class).invoke(null, handle, "smoke.rml");
            nativeType.getMethod("render", long.class).invoke(null, handle);
            nativeType.getMethod("resize", long.class, int.class, int.class, float.class).invoke(null, handle, 800, 600, 1f);
            nativeType.getMethod("render", long.class).invoke(null, handle);
            if (!drewGlyphs[0]) {
                throw new AssertionError("No glyphs drawn for the registered font");
            }
        } finally { nativeType.getMethod("destroy", long.class).invoke(null, handle); }
        if (!geometry.isEmpty() || !textures.isEmpty()) throw new AssertionError("Native resources leaked");
        try {
            nativeType.getMethod("render", long.class).invoke(null, handle);
            throw new AssertionError("Destroyed handle accepted");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            if (!(expected.getCause() instanceof IllegalStateException)) throw expected;
        }
        System.out.println("PASS: RmlUi JNI create, draw, resize, release and stale-handle rejection");
    }
}
