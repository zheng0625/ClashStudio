# JNI callbacks use names determined by the bundled Go bridge.
-keep class io.github.oviron.libmihomo.** { *; }
-keep class go.** { *; }
-keepclassmembers class * implements io.github.oviron.libmihomo.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
# ConfigEngine uses SafeConstructor with plain maps/lists only. Android lacks
# the desktop JavaBeans introspection path for arbitrary POJOs.
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-keepclassmembers enum org.yaml.snakeyaml.** { *; }
# Both static loggers call Class.getPackage().getName(). Android returns null
# for the unnamed package that R8 otherwise moves these classes into.
-keep class org.yaml.snakeyaml.TypeDescription { *; }
-keep class org.yaml.snakeyaml.introspector.PropertySubstitute { *; }
