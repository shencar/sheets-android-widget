# Google API Client
-keep class com.google.api.** { *; }
-keep class com.google.auth.** { *; }
-keep class com.google.http.** { *; }
-dontwarn com.google.api.**
-dontwarn com.google.auth.**
-dontwarn org.apache.http.**
-dontwarn com.sun.net.httpserver.**
-dontwarn java.awt.**

# Gson
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
