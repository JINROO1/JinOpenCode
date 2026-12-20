# ProGuard / R8 keep rules for JinOpenCode
# Note: isMinifyEnabled remains false in app/build.gradle.kts until release keystore
# setup and full on-device smoke testing are completed.

# Debug stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room entities, DAOs & generated implementations
-keep class com.example.data.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep org.json & Kotlin reflection metadata used by coroutines/serialization
-keep class org.json.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# DataStore & Android Keystore crypto helper
-keep class androidx.datastore.** { *; }
-keep class com.example.data.ApiKeyCipher { *; }

# Local WebView preview & Compose safety
-keepclassmembers class * extends android.webkit.WebChromeClient { *; }
-keepclassmembers class * extends android.webkit.WebViewClient { *; }
