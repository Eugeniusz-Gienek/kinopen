# Open source: nothing to hide, and crash details point at real lines
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Finds its algorithms by their names
-keep class com.jcraft.jsch.** { *; }
-dontwarn org.apache.logging.log4j.**
-dontwarn org.newsclub.net.unix.**
-dontwarn com.sun.jna.**

# Finds what listens to it by a mark
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler *;
}
-dontwarn javax.el.**

# For things a phone doesn't have
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.login.**
-dontwarn com.sun.security.jgss.**
-dontwarn com.ibm.security.jgss.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn com.google.**

# Only named when an answer is broken
-dontwarn java.rmi.**
