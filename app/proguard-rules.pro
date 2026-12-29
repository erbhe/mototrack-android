# ProGuard rules for MotoTrack
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class id.mototrack.app.domain.model.** { *; }
-keep class id.mototrack.app.domain.export.** { *; }
