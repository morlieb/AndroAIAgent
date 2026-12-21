# AndroAIAgent — R8 / ProGuard Hardening Rules

# PdfBox-Android
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.**
-dontwarn org.w3c.**

# WorkManager & Workers
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class de.androaiagent.app.android.CronWorker { *; }

# BroadcastReceivers
-keep class de.androaiagent.app.android.TimerAlarmReceiver { *; }
-keep class de.androaiagent.app.android.TimerActionReceiver { *; }
-keep class de.androaiagent.app.android.BootRescheduleReceiver { *; }

# Native llama.cpp JNI bridge & callbacks
-keep class de.androaiagent.app.core.inference.NativeLlamaBridge { *; }
-keep interface de.androaiagent.app.core.inference.NativeTokenCallback { *; }
-keep class * implements de.androaiagent.app.core.inference.NativeTokenCallback {
    public void onToken(java.lang.String);
}

# Foreground Service
-keep class de.androaiagent.app.android.AgentForegroundService { *; }

# Biometric
-keep class androidx.biometric.** { *; }
-dontwarn androidx.biometric.**

# Strip verbose debug logs in release APK
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
