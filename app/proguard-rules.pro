# R8 keep rules for the release build.

# SMBJ creates protocol messages, signers and ciphers by reflection and through Bouncy Castle providers.
-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
# MBassador (SMBJ event bus) finds handlers by annotations and reflection.
-keep class net.engio.mbassy.** { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
# SLF4J without a binding falls back to its no-op logger.
-dontwarn org.slf4j.**
# Optional JVM classes referenced by the SMB stack that Android does not provide.
-dontwarn javax.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.**
-dontwarn java.lang.management.**

# Android XR system extensions are provided by the device at runtime.
-dontwarn com.android.extensions.xr.**
# Impress / split-engine renderer and ARCore are called from native code.
-keep class com.google.androidxr.** { *; }
-keep class com.google.imp.** { *; }
-keep class com.google.ar.** { *; }
-keep class androidx.xr.** { *; }
# Objects handed to the system XR extensions (callbacks, including desugared lambdas) must keep the
# method names the system calls, because those interfaces are not on the build classpath.
-keep class * implements com.android.extensions.xr.** { *; }
# Stubs for the callback interfaces implemented by lambdas live in :xr-extensions-stub (compileOnly).

