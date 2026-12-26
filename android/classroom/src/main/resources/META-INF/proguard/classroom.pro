# Rules for R8 in the app. Bouncy Castle and Apache MINA SSHD find much of themselves by name.
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jcajce.interfaces.** { *; }
-keep class org.bouncycastle.jcajce.spec.** { *; }
-keep class * extends org.apache.sshd.common.util.security.SecurityProviderRegistrar { <init>(); }
-keep class org.apache.sshd.common.util.security.** { *; }
-keep class org.apache.sshd.common.io.nio2.** { *; }
-keep class * implements org.apache.sshd.common.io.IoServiceFactoryFactory { <init>(); }
# Its enums and properties are looked up by name.
-keepclassmembers enum org.apache.sshd.** { *; }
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
