# ProGuard / R8 rules for JinCoder (dev.jin.coder)
# Enabled for release builds (isMinifyEnabled = true, isShrinkResources = true).

# Preserve readable stack traces for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Kotlin metadata (required by Room/Moshi/reflection)
-keep class kotlin.Metadata { *; }

# Room entities, DAOs & generated implementations
-keep class dev.jin.coder.data.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Android Keystore crypto helper & DataStore
-keep class dev.jin.coder.data.ApiKeyCipher { *; }
-keep class androidx.datastore.** { *; }

# Preserve org.json models
-keep class org.json.** { *; }

# Coroutines safety
-dontwarn kotlinx.coroutines.**

# OkHttp, Okio & Retrofit
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.beans.**
-dontwarn org.slf4j.**
-keepattributes Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**

# Moshi & Kotlin codegen adapters
-keep class com.squareup.moshi.** { *; }
-keepclassmembers class * {
    @com.squareup.moshi.* <fields>;
    @com.squareup.moshi.* <methods>;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-dontwarn com.squareup.moshi.**

# Commons Compress & Tukaani XZ (used for Debian rootfs .tar.xz extraction)
-keep class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**
-keep class org.tukaani.xz.** { *; }
-dontwarn org.tukaani.xz.**

# Firebase AI / AppCheck optional references
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# JNI native bridge: keep exact class & method names matching libopencode_pty.so exports
-keep class com.example.proot.NativePtyBridge { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class dev.jin.coder.proot.** { *; }

# Local WebView preview & Compose callbacks
-keepclassmembers class * extends android.webkit.WebChromeClient { *; }
-keepclassmembers class * extends android.webkit.WebViewClient { *; }
