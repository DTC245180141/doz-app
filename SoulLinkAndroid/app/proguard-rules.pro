# =============================================================================
# SoulLink R8 Full Mode Keep Rules (AGP 9.5+ Default Full Mode)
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
# Activity & ProfileInstaller Entry Points
# -----------------------------------------------------------------------------
-keep class com.soullink.android.MainActivity { *; }
-dontwarn androidx.profileinstaller.**
-keep class * implements androidx.glance.appwidget.action.ActionCallback { public <init>(); }

# -----------------------------------------------------------------------------
# CameraX (Core, Camera2, Lifecycle, Video, View)
# -----------------------------------------------------------------------------
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class androidx.camera.core.** { *; }
-keep class androidx.camera.camera2.** { *; }
-keep class androidx.camera.lifecycle.** { *; }
-keep class androidx.camera.video.** { *; }
-keep class androidx.camera.view.** { *; }
-keepclassmembers class * extends androidx.camera.core.impl.CameraCaptureCallback { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod
-dontwarn androidx.camera.**

# -----------------------------------------------------------------------------
# Google ML Kit Barcode / QR Scanning (CCCD & Profile QR)
# -----------------------------------------------------------------------------
-keep class com.google.mlkit.** { *; }
-keepclassmembers class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_vision_barcode.**
-dontwarn com.google.android.gms.internal.mlkit_vision_common.**

# -----------------------------------------------------------------------------
# WebRTC (io.getstream:stream-webrtc-android / org.webrtc)
# -----------------------------------------------------------------------------
-keep class org.webrtc.** { *; }
-keepclassmembers class org.webrtc.** { *; }
-dontwarn org.webrtc.**
