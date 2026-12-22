# Baterion release rules
-keep class com.baterion.app.db.** { *; }
-keep class com.baterion.app.domain.** { *; }
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}

# Shizuku instancia el servicio de wakelocks por nombre de clase.
-keep class com.baterion.app.data.WakelockUserService { *; }
-keep class com.baterion.app.IWakelockService { *; }
-keep class com.baterion.app.IWakelockService$* { *; }
