# Elumem: what R8 is told beyond each library's own rules
# =======================================================
# The libraries (kotlinx.serialization, Room, WorkManager, Firebase, OkHttp,
# Coil, Compose) bring the rules they need. Nothing in the app is reached by
# reflection: every service, receiver and activity is named in the manifest.

# Names stay as written: the app is not secret, and a crash read with
# `adb logcat -b crash` must point at real classes and lines.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
