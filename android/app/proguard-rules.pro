# Keep kotlinx.serialization models for Freefall protocol v1
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.freefall.android.protocol.** {
    *** Companion;
}
-keepclasseswithmembers class com.freefall.android.protocol.** {
    kotlinx.serialization.KSerializer serializer(...);
}
