# R8 rules for the release build. Libraries bring their own rules (kotlinx.serialization,
# usb-serial-for-android, Tink, OkHttp, AndroidX); only what is specific to this app goes here.

# WorkManager's database (Room 2.6.1, via work-runtime 2.10.1): Room creates WorkDatabase_Impl
# through its no-arg constructor by reflection, but Room 2.6's own rule only keeps the class, and
# R8 full mode then removes the constructor. The app crashed at startup without this
# (NoSuchMethodException: WorkDatabase_Impl.<init>). Room 2.7+ ships this rule itself.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Error messages show e.javaClass.simpleName to the user ("Restore failed: <name>"): keep the
# exception class names readable instead of "a", "b", ...
-keepnames class * extends java.lang.Throwable

# Line numbers in stack traces (Play Console deobfuscates them with the mapping in the bundle).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
