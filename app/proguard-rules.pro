# Keep AppWidget/Service entry points (referenced from the manifest, kept by AAPT rules).

# Smartspacer plugin SDK: its models cross into Smartspacer as Bundles/Parcelables; the SDK docs ask
# for this keep when a target can have a title only.
-keep class com.kieronquinn.app.smartspacer.sdk.** { *; }

# Launcher mode AIDL (IGlanceProvider / IGlanceListener): descriptors must keep their names.
-keep class dev.dawnofwar911.enhancedglance.api.** { *; }

# Swipe test widget: androidx.compose.remote (alpha) writes the document; keep it whole while it is
# an experiment (operations register by reflection-free tables, but alpha builds aren't R8-tested
# here), and don't fail the build on optional classes it references (Compose, JVM-only bits).
-keep class androidx.compose.remote.** { *; }
-dontwarn androidx.compose.remote.**
