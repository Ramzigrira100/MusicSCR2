# Keep hook engines and reflective entry points.
-keep class top.canyie.pine.** { *; }
-dontwarn top.canyie.pine.**
-keep class com.bytedance.shadowhook.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-keep class com.orbit.menu.HookDemo { *; }

# LibXposed API is compileOnly and supplied by LSPosed inside the target process.
-dontwarn io.github.libxposed.**
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
-keep class com.orbit.menu.xposed.OrbitXposedModule { *; }
-keep class com.orbit.menu.xposed.NativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
