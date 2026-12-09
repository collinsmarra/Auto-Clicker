# Auto Clicker ProGuard / R8 Rules

# Keep service entry points referenced from AndroidManifest.xml
-keep class com.example.accessibility.AutoClickerAccessibilityService { *; }
-keep class com.example.overlay.OverlayControlService { *; }

# Keep Moshi @JsonClass models and generated JsonAdapters
-keepclassmembers class com.example.data.model.** { *; }
-keep class com.example.data.model.**JsonAdapter { *; }

# Preserve source file & line numbers for clean crash diagnostics
-keepattributes SourceFile,LineNumberTable
