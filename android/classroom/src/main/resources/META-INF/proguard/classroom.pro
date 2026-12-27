# Rules for R8 in the app. Bouncy Castle and Apache MINA SSHD find much of themselves by name.
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jcajce.interfaces.** { *; }
-keep class org.bouncycastle.jcajce.spec.** { *; }
# MINA makes proxies of its listener interfaces and looks up classes, enums and properties by name: what is used of it
# stays as it is.
-keep,allowshrinking class org.apache.sshd.** { *; }
-keep class org.apache.sshd.common.util.security.** { *; }
-keep class org.apache.sshd.common.io.nio2.** { *; }
# Optional parts and classes Android does not have.
-dontwarn org.apache.sshd.**
-dontwarn org.bouncycastle.**
-dontwarn net.i2p.crypto.eddsa.**
-dontwarn org.slf4j.**
-dontwarn javax.management.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.login.**
-dontwarn java.rmi.**

# SLF4J looks for it by its name. Without it nobody sees what goes wrong here.
-keep class org.slf4j.jul.JULServiceProvider { <init>(); }
