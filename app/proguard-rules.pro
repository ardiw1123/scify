# Keep manifest-declared Scify components under AGP 9.1 R8 class repackaging
-keep public class io.github.ardiw1123.scify.ScifyApplication { *; }
-keep public class io.github.ardiw1123.scify.MainActivity { *; }
-keep public class io.github.ardiw1123.scify.service.ScifyForegroundService { *; }
-keep public class io.github.ardiw1123.scify.service.WebPlayerForegroundService { *; }
-keep public class io.github.ardiw1123.scify.service.ScifyTileService { *; }

# Keep kotlinx.serialization serializers and companion factories under R8 repackaging
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.ardiw1123.scify.**$$serializer { *; }
-keepclassmembers class io.github.ardiw1123.scify.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.ardiw1123.scify.** {
    kotlinx.serialization.KSerializer serializer(...);
}
