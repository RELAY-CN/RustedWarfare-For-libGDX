-keep class kim.der.relaycn.rwgdx.host.RwGdxActivity { *; }
-keep class kim.der.relaycn.rwgdx.host.PluginPickerActivity { *; }
-keep class kim.der.relaycn.rwgdx.host.DefaultAndroidGameIntegration { *; }
# 原版 DEX 单独合并。同包访问器不能被改名为原版已有的短类名。
-keep class com.corrodinggames.rts.appFramework.ServerPromptKt { *; }
-keep class com.corrodinggames.rts.gameFramework.j.RoomChat { *; }
-keep class com.corrodinggames.rts.gameFramework.AndroidProtocolHost { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-keep class com.badlogic.gdx.backends.android.AndroidInput { *; }
-keep interface kim.der.relaycn.rwframework.ui.GameUiFactory { *; }
# 外部 DEX 插件与宿主共享公开契约，名称及方法签名不能混淆。
-keep class kim.der.relaycn.rwframework.plugin.** { *; }
-keep class kim.der.relaycn.rwframework.protocol.** { *; }
-keep class kim.der.relaycn.rwframework.ui.** { *; }
-keep class * implements kim.der.relaycn.rwframework.plugin.GamePlugin { *; }
-keep class kim.der.relaycn.rwgdx.plugin.UiAssets { *; }
-keep class kim.der.relaycn.rwgdx.ui.** { *; }
# 插件 DEX 以宿主为父加载器，Kotlin 标准库只有宿主这一份；按宿主自身引用裁剪会让插件缺类。
-keep class kotlin.** { *; }
-keep class kim.der.relaycn.rwframework.** { public protected *; }
-keep class !kim.der.relaycn.rwgdx.host.**,kim.der.relaycn.rwgdx.** { public protected *; }
-dontwarn kotlin.**
# 插件使用平台无关的 libGDX API；宿主后端按实际引用保留，避免引入可选 Fragment 宿主。
-keep class !com.badlogic.gdx.backends.**,com.badlogic.gdx.** { public protected *; }
-keepclassmembers class com.badlogic.gdx.backends.android.AndroidApplication { *; }
# Scene2D 的 ReflectionPool 用 Class 对象查找无参构造，允许 R8 改名。
-keep,allowobfuscation class com.badlogic.gdx.graphics.g2d.GlyphLayout$GlyphRun { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.scenes.scene2d.InputEvent { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.scenes.scene2d.Stage$TouchFocus { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.scenes.scene2d.utils.ChangeListener$ChangeEvent { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.scenes.scene2d.utils.FocusListener$FocusEvent { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.scenes.scene2d.ui.Table$DebugRect { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.math.Rectangle { public <init>(); }
-keep,allowobfuscation class com.badlogic.gdx.utils.Array { public <init>(); }
-dontwarn org.jetbrains.annotations.**
