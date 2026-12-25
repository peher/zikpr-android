# Keep kotlinx.serialization classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class fr.peher.zikpr.data.**$$serializer { *; }
-keepclassmembers class fr.peher.zikpr.data.** {
    *** Companion;
}
-keepclasseswithmembers class fr.peher.zikpr.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
