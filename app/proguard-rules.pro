# Buddy List v2 Release R8 / ProGuard rules
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

# Keep app data models, domain models, and Android SMS/MMS receivers
-keep class com.sudocodyk.buddylist.data.** { *; }
-keep class com.sudocodyk.buddylist.domain.** { *; }
-keep class com.sudocodyk.buddylist.platform.sms.** { *; }

# Socket.IO / Engine.IO
-keep class io.socket.** { *; }
-dontwarn io.socket.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# AndroidX Security Crypto / Tink
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.errorprone.annotations.**

# ExifInterface & Coil
-keep class androidx.exifinterface.media.ExifInterface { *; }
-dontwarn coil.**
