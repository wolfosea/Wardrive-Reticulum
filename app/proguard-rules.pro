# Keep reticulum-kt and LXMF-kt — they use reflection for interface discovery
-keep class network.reticulum.** { *; }
-keep class network.reticulum.lxmf.** { *; }

# Keep MapLibre
-keep class org.maplibre.** { *; }
-keep class org.maplibre.geojson.** { *; }

# Keep Hilt-generated components
-keep class dagger.hilt.** { *; }
-keep @dagger.hilt.android.AndroidEntryPoint class * { *; }

# Kotlin serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# reticulum-kt mentions a JDK 16+ class for Unix-domain sockets that Android does not have. The code path
# that uses it is not taken on Android (the debug build references it too), so R8 need not warn.
-dontwarn java.net.UnixDomainSocketAddress

# msgpack (used by reticulum-kt for every packet and the known-destinations file) picks its buffer
# implementation by class name at run time; without this the Reticulum start fails in release builds
# with ClassNotFoundException: org.msgpack.core.buffer.MessageBufferU.
-keep class org.msgpack.** { *; }
-dontwarn org.msgpack.**
