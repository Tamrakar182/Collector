# MediaPipe reaches into Java classes from native code.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.auto.value.**
-dontwarn javax.annotation.**
# MediaPipe's logger finds its caller by walking the stack; renamed or inlined, it throws and no model loads.
-keep class com.google.common.flogger.** { *; }
