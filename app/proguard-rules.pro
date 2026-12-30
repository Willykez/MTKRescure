# ==============================================================================
# MtkRescue Hardened R8 / ProGuard Configuration
# Used with proguard-android-optimize.txt + isMinifyEnabled = true + isShrinkResources = true
# ==============================================================================

# ------------------------------------------------------------------------------
# 1. Hardened Obfuscation & Shrinking Hygiene
# ------------------------------------------------------------------------------
# Flatten obfuscated packages to hinder reverse engineering while reducing DEX size.
-repackageclasses ''
-allowaccessmodification

# Keep line numbers for diagnostics, but strip original Kotlin/Java source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve required runtime annotations and generic signatures for AndroidX/Coroutines.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Remove verbose/debug/info system Log calls from release bytecode.
# Note: MtkRescue's in-app structured @LOG EventLogger is NOT affected by these rules.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static boolean isLoggable(java.lang.String, int);
}

# Strip Kotlin runtime null-check parameter string literals to shrink DEX and reduce metadata leakage.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
}

# ------------------------------------------------------------------------------
# 2. Entry Points & Reflection-Instantiated Components
# ------------------------------------------------------------------------------
# AndroidViewModel instantiated via ViewModelProvider.AndroidViewModelFactory(Application)
-keep class com.example.ui.viewmodel.MtkRescueViewModel {
    public <init>(android.app.Application);
}

# Keep Activity entry point referenced by AndroidManifest.xml
-keep public class com.example.MainActivity extends android.app.Activity {
    public <init>();
}

# Keep enum values()/valueOf() methods in case Android/Compose tooling accesses them reflectively.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep @Keep annotated classes/members intact.
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Keep BroadcastReceiver and Service subclasses referenced by framework/Manifest.
-keep class * extends android.content.BroadcastReceiver { *; }
-keep public class * extends android.app.Service { *; }

# Keep JSON / firmware metadata data models against aggressive field/constructor shrinking.
-keep class com.example.core.mtk.XFlashCommandMap { *; }
-keep class com.example.core.mtk.ScatterFirmwareIdentity { *; }
-keep class com.example.core.mtk.ScatterPartition { *; }
-keep class com.example.core.mtk.ScatterParseResult { *; }

# ------------------------------------------------------------------------------
# 3. Kotlin Coroutines & AtomicUpdater Safety
# ------------------------------------------------------------------------------
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# ------------------------------------------------------------------------------
# 4. Suppress Harmless Compile-Time Optional Dependency Warnings
# ------------------------------------------------------------------------------
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
-dontwarn org.slf4j.**
