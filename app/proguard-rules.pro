# Attributes needed by reflection-based libraries.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod

# --- kotlinx-serialization (@Serializable models in :core, backup format) ---
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
    static ** INSTANCE;
}
-keepclasseswithmembers class app.fueltracker.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.fueltracker.core.**$$serializer { *; }
-keepclassmembers class app.fueltracker.core.** {
    *** Companion;
}
-dontwarn kotlinx.serialization.**

# --- Room: entities and DAOs; generated *_Impl classes are kept by Room's own consumer rules ---
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# --- WorkManager: workers are instantiated reflectively ---
-keep class app.fueltracker.work.DailyCheckWorker { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# --- Components declared in the manifest ---
-keep class app.fueltracker.tracking.RideTrackingService { *; }
-keep class app.fueltracker.tracking.TransitionReceiver { *; }
-keep class app.fueltracker.tracking.RideConfirmReceiver { *; }
-keep class app.fueltracker.tracking.BootReceiver { *; }
-keep class app.fueltracker.FuelTrackerApp { *; }
-keep class app.fueltracker.MainActivity { *; }

# --- Play Services location / Activity Recognition (parcelables read from intents) ---
-keep class com.google.android.gms.location.ActivityTransitionResult { *; }
-keep class com.google.android.gms.location.ActivityTransitionEvent { *; }
-keep class com.google.android.gms.location.ActivityTransition { *; }
-keep class com.google.android.gms.location.LocationResult { *; }
-keep class com.google.android.gms.location.LocationAvailability { *; }
-dontwarn com.google.android.gms.**
