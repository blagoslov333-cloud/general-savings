# Blagoslov333 Money R8 / ProGuard rules (100% offline, local release build)
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Room database & entities
-keep class * extends androidx.room.RoomDatabase
-keep class com.blagoslov333.money.data.** { *; }

# Gson bridge & backup payloads
-keep class com.blagoslov333.money.bridge.** { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# ONNX Runtime Android JNI bindings
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# PDFBox-Android (plain receipt PDF text extraction)
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# ZXing QR decoder
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
