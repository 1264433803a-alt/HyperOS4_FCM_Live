-dontwarn io.github.libxposed.annotation.**
-dontwarn io.github.libxposed.service.**
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
-keep public class io.github.howard20181.hyperos.fcmlive.hyperos4.SettingsActivity { *; }
-keep class io.github.libxposed.service.** { *; }

-keep class io.github.howard20181.hyperos.fcmlive.hyperos4.SettingsActivity$* extends android.graphics.drawable.Drawable { *; }
