# Keep Kotlinx Serialization generated classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.epgtoday.tv.**$$serializer { *; }
-keepclassmembers class com.epgtoday.tv.** {
    *** Companion;
}
-keepclasseswithmembers class com.epgtoday.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}
