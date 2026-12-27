# Rules of :classroom come with that module.

# :drives. smbj sends its events with MBassador, which finds the receivers by annotation. Parts for the
# Java expression language and Kerberos are missing on Android and not used.
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class * { @net.engio.mbassy.listener.Handler *; }
-keep class com.hierynomus.** { *; }
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.security.x509.**

# Found by its name; without it nobody sees what goes wrong in :classroom.
-keep class org.slf4j.jul.JULServiceProvider { <init>(); }
