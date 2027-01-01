# AndroidViewModel is constructed reflectively by the Activity's default factory.
-keep class studio.clash.android.StudioModel {
    public <init>(android.app.Application);
}
# The AAR supplies its JNI rules. Keep callbacks implemented in the host too.
-keep class * implements io.github.oviron.libmihomo.TunInterface { *; }
-keep class * implements io.github.oviron.libmihomo.InvokeInterface { *; }
# ConfigEngine uses SafeConstructor and dumps only maps, lists and scalars.
# SnakeYAML's optional JavaBeans introspection is unavailable on Android.
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
