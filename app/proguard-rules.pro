# Started by Shizuku through its class name.
-keep class com.spark.optimizer.shizuku.SparkShellService { *; }
-keep class com.spark.optimizer.shizuku.ISparkShell* { *; }
# Readable stack traces in the on-device error log.
-keepattributes SourceFile,LineNumberTable
-dontobfuscate
