# AdMob (Google Play Services Ads)
-keep class com.google.android.gms.ads.** { *; }
-keep class com.google.ads.** { *; }

# Google UMP (User Messaging Platform) — 개인정보 동의 양식
-keep class com.google.android.ump.** { *; }

# App components and data models
-keep class com.example.baro.MainActivity { *; }
-keep class com.example.baro.FloatingOverlayService { *; }
-keep class com.example.baro.AppInfo { *; }
-keep class com.example.baro.AppPrefs { *; }
-keep class com.example.baro.UiState { *; }
-keep class com.example.baro.BakingViewModel { *; }
-keep class com.example.baro.FlashlightHelper { *; }
-keep class com.example.baro.CounterHelper { *; }
-keep class com.example.baro.StopwatchHelper { *; }

# Firebase
-keep class com.google.firebase.** { *; }

# WorkManager
-keep class androidx.work.** { *; }

# Attributes required for reflection & debugging
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Kotlin Metadata
-keep class kotlin.Metadata { *; }
