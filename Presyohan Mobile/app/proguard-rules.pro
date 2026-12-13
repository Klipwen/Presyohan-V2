# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
## Keep Apache POI, XMLBeans, and StAX classes used at runtime
-keep class org.apache.poi.** { *; }
-keep class org.apache.xmlbeans.** { *; }
-keep class javax.xml.stream.** { *; }
-keep class com.fasterxml.aalto.** { *; }
-keep class org.codehaus.stax2.** { *; }
-keep class org.dhatim.fastexcel.** { *; }

## Kotlinx Serialization & Supabase
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class *$$serializer {
    public static final ** INSTANCE;
}
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }
-dontwarn java.lang.management.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-keep class com.presyohan.app.model.** { *; }
-keep class com.presyohan.app.** implements kotlinx.serialization.KSerializer { *; }

## Google Play Billing & In-App Updates
-keep class com.android.billingclient.** { *; }
-keep class com.google.android.gms.internal.play_billing.** { *; }
-keep class com.google.android.play.core.** { *; }
