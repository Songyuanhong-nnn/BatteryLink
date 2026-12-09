# BatteryLink ProGuard
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.batterylink.app.model.** { *; }
-keep class com.google.gson.reflect.TypeToken
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
