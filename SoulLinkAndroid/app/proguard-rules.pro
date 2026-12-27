# =============================================================================
# Meyin R8 Full Mode Keep Rules (AGP 9.5+ Default Full Mode)
# =============================================================================

# Retain generic signatures and nested class metadata needed by JNA/UniFFI reflection
-keepattributes Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# -----------------------------------------------------------------------------
# JNA (Java Native Access) — required by UniFFI Kotlin bindings
# -----------------------------------------------------------------------------
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure {
    <fields>;
    <init>(...);
}
-keep class * implements com.sun.jna.Structure$ByReference { *; }
-keep class * implements com.sun.jna.Structure$ByValue { *; }
-keepclassmembers class * implements com.sun.jna.Callback {
    <methods>;
}
-keepclassmembers class * implements com.sun.jna.Library {
    <methods>;
}
-dontwarn com.sun.jna.**
-dontwarn java.awt.**

# -----------------------------------------------------------------------------
# UniFFI Generated Bindings (uniffi.soullink_core)
# -----------------------------------------------------------------------------
-keep class uniffi.soullink_core.** { *; }
-keepclassmembers class uniffi.soullink_core.** { *; }
-dontwarn uniffi.**

# -----------------------------------------------------------------------------
# Activity, ProfileInstaller & Glance AppWidget Entry Points
# -----------------------------------------------------------------------------
-keep class com.soullink.android.MainActivity { *; }
-dontwarn androidx.profileinstaller.**
-keep class * implements androidx.glance.appwidget.action.ActionCallback { public <init>(); }

# -----------------------------------------------------------------------------
# CameraX (Provider & Capture Callback — complements CameraX consumer rules)
# -----------------------------------------------------------------------------
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keepclassmembers class * extends androidx.camera.core.impl.CameraCaptureCallback { *; }
-dontwarn androidx.camera.**

# -----------------------------------------------------------------------------
# Google ML Kit Barcode / QR Scanning (complements ML Kit consumer rules)
# -----------------------------------------------------------------------------
-keepclassmembers class com.google.mlkit.** {
    native <methods>;
}
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_vision_barcode.**
-dontwarn com.google.android.gms.internal.mlkit_vision_common.**

# -----------------------------------------------------------------------------
# WebRTC JNI Entry Points (complements stream-webrtc-android consumer rules)
# -----------------------------------------------------------------------------
-keep class org.webrtc.CalledByNative
-keepclassmembers class org.webrtc.** {
    @org.webrtc.CalledByNative <methods>;
    @org.webrtc.CalledByNative <init>(...);
    native <methods>;
}
-dontwarn org.webrtc.**
