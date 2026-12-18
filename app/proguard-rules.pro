# Baterion release rules
-keep class com.baterion.app.db.** { *; }
-keep class com.baterion.app.domain.** { *; }
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}
