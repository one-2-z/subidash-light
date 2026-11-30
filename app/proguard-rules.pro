# A log's stack trace is read with the mapping file of its build (app/build/outputs/mapping/builds).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-dontwarn java.awt.**

# UsbSerialProber finds each driver's constructor and getSupportedDevices() by reflection.
-keep class com.hoho.android.usbserial.** { *; }

# Tile sources and overlays by name in a library with no rules of its own.
-keep class org.osmdroid.** { *; }

-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.jspecify.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.re2j.**

