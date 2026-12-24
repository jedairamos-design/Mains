# MediaPipe's native code looks these up by name.
-keep class com.google.mediapipe.** { *; }
# Its logger walks the call stack to find its caller, which breaks if renamed or inlined.
-keep class com.google.common.flogger.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# Optional parts of MediaPipe this app does not ship or use.
-dontwarn androidx.work.**
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.mediapipe.proto.**
