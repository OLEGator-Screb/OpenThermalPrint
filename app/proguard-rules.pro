# Keep kotlinx.serialization generated serializers and AIDL plugin stubs.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.openthermalprint.core.model.**$$serializer { *; }
-keepclassmembers class app.openthermalprint.core.model.** {
    *** Companion;
}
-keepclasseswithmembers class app.openthermalprint.core.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class app.openthermalprint.plugin.** { *; }
