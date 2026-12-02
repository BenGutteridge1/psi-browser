# GeckoView, tor-android and Media3 ship their own consumer rules.
# jtorctl is used reflectively by tor-android.
-keep class net.freehaven.tor.control.** { *; }
-dontwarn net.freehaven.tor.control.**
-dontwarn org.slf4j.**
# tor-android's native code reads TorService fields and methods by name.
-keep class org.torproject.jni.** { *; }
# IPtProxy (Go mobile bindings) is called from native code by name.
-keep class IPtProxy.** { *; }
-keep class go.** { *; }

# Release builds: no informational logging (page addresses, extension messages). Warnings and errors stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
