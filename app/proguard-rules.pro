# Keep gomobile bindings intact.
-keep class go.** { *; }
-keep class libv2ray.** { *; }
# Entry points referenced from the manifest / reflection-free, kept for safety.
-keep class com.pronet.android.ProNetVpnService { *; }
-keep class com.pronet.android.ProNetTileService { *; }
-keep class com.pronet.android.BootReceiver { *; }
-keep class com.pronet.android.ProNetWidgetProvider { *; }
-keep class com.pronet.android.MainActivity { *; }
-dontwarn org.json.**
