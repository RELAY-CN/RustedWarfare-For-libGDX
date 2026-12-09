/** 通过生产宿主入口装载插件 JNI，并实际调用原版 native setup。 */
class LibRocketNativeSmoke {
    public static void main(String[] args) throws Exception {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        AutoCloseable plugins = null;
        if (args.length > 0 && args[0].equals("--nested")) {
            Object owner = Class.forName("kim.der.relaycn.rwgdx.host.DesktopPluginLoader")
                .getConstructor(java.util.List.class).newInstance(java.util.List.of());
            plugins = (AutoCloseable) owner;
            loader = (ClassLoader) owner.getClass().getMethod("getLoader").invoke(owner);
        }
        try {
            Class.forName("kim.der.relaycn.rwgdx.host.DesktopNativeLibraries")
                .getMethod("initializeLibRocket", ClassLoader.class).invoke(null, loader);
            Probe instance = new Probe();
            instance.setup();
            if (instance.translations == 0 || instance.translations > 1000) {
                throw new AssertionError("libRocket setup translation callbacks: " + instance.translations);
            }
            instance.setDimensionsWrap(640, 480);
            instance.update();
            instance.closeActiveDocument();
            System.out.println("PASS: libRocket native setup and " + instance.translations + " Java callbacks");
        } finally { if (plugins != null) plugins.close(); }
    }

    // 原版基类翻译依赖完整游戏；这里只验证 JNI 回调和 context 初始化。
    public static class Probe extends com.LibRocket {
        int translations;
        // null 表示没有替换，原生解析器才会停止重新解析相同文本。
        @Override public String TranslateString(String text) { translations++; return null; }
    }
}
