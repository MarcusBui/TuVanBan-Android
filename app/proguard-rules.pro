# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class vn.tuvanban.**$$serializer { *; }
-keepclassmembers class vn.tuvanban.** {
    *** Companion;
}
-keepclasseswithmembers class vn.tuvanban.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# EdDSA (net.i2p.crypto:eddsa)
-keep class net.i2p.crypto.eddsa.** { *; }
-dontwarn net.i2p.crypto.eddsa.**

# ML Kit Text Recognition
-keep class com.google.mlkit.vision.text.** { *; }
-dontwarn com.google.mlkit.vision.text.**

# Tesseract4Android: giữ API JNI (TessBaseAPI) khỏi bị R8 đổi tên/xóa.
-keep class com.googlecode.tesseract.android.** { *; }

# PdfBox-Android: giữ API trích text khỏi bị R8 đổi tên/xóa (như Law Viewer).
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
