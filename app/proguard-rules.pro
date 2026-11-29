# Keep the QNN and LiteRT delegates: they are loaded by native code through JNI and by reflection.
-keep class com.qualcomm.qti.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keep class org.tensorflow.lite.** { *; }
-dontwarn com.qualcomm.qti.**
-dontwarn org.tensorflow.lite.**
