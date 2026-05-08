# Keep crash handler so stack traces remain readable
-keep class com.apkvault.app.utils.CrashHandler { *; }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
