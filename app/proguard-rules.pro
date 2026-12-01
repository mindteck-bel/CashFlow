# Strip all debug/info/verbose Android Log calls and stdout prints in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
-assumenosideeffects class kotlin.io.ConsoleKt {
    public static void print(...);
    public static void println(...);
}

# Keep SQLCipher JNI bindings
-keep class net.zetetic.database.sqlcipher.** { *; }
-keep class net.zetetic.database.** { *; }

# Keep BouncyCastle Argon2id KDF & parameter classes
-keep class org.bouncycastle.crypto.generators.Argon2BytesGenerator { *; }
-keep class org.bouncycastle.crypto.params.Argon2Parameters { *; }
-keep class org.bouncycastle.crypto.params.Argon2Parameters$Builder { *; }

# Keep Room generated database implementation & Hilt workers
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.work.CoroutineWorker { *; }

# Keep kotlinx.serialization routes & models
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.cashflow.**$$serializer { *; }
-keepclassmembers class com.cashflow.** {
    *** Companion;
}
-keepclasseswithmembers class com.cashflow.** {
    kotlinx.serialization.KSerializer serializer(...);
}
