# Keep kotlinx.serialization models for ARQ0N protocol v1
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.arq0n.android.protocol.** {
    *** Companion;
}
-keepclasseswithmembers class com.arq0n.android.protocol.** {
    kotlinx.serialization.KSerializer serializer(...);
}
