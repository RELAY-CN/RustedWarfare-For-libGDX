/** 在独立 JVM 中初始化随插件打包的 JNI 库，不依赖游戏窗口。 */
class RmlNativeSmoke {
    public static void main(String[] args) throws Exception {
        Class.forName("kim.der.relaycn.rwgdx.rmlui.RmlNative");
        System.out.println("Bundled RmlUi JNI library loaded");
    }
}
