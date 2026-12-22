# EMIGuard Customer ProGuard / R8 Rules
-keepattributes *Annotation*, Signature
-keepclassmembers class in.emiguard.core.model.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
