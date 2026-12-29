# Keep AppWidget/Service entry points (referenced from the manifest, kept by AAPT rules).

# Smartspacer plugin SDK: its models cross into Smartspacer as Bundles/Parcelables; the SDK docs ask
# for this keep when a target can have a title only.
-keep class com.kieronquinn.app.smartspacer.sdk.** { *; }

# Launcher mode AIDL (IGlanceProvider / IGlanceListener): descriptors must keep their names.
-keep class dev.dawnofwar911.enhancedglance.api.** { *; }
