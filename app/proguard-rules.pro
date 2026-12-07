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
-dontwarn io.github.libxposed.**
