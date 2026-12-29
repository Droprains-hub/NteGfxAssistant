-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

# LSPosed 入口由 META-INF/xposed/java_init.list 按类名字符串加载，类名必须原样保留。
-keep class com.yunxi.ntegfx.xposed.** { *; }
-keep class * extends io.github.libxposed.api.XposedModule { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
# JNI 入口名固定为 Java_com_yunxi_ntegfx_wuwa_UidNative_start。
-keep class com.yunxi.ntegfx.wuwa.UidNative { *; }
-dontwarn io.github.libxposed.**

-keep class com.yunxi.ntegfx.wuwa.ShellUserService { *; }
-keepclassmembers class rikka.shizuku.Shizuku {
    private static rikka.shizuku.ShizukuRemoteProcess newProcess(java.lang.String[], java.lang.String[], java.lang.String);
}
