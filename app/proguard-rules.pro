# R8 rules (phase 10)

# Balaam's Donkey: keep reflective MediaPipe GenAI and llama.cpp JNI entry points
-keep class com.google.mediapipe.tasks.genai.** { *; }
-keep class dev.ffmpegkit.llama.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn javax.lang.model.**
-dontwarn com.google.auto.value.**
-dontwarn com.google.mediapipe.framework.image.**
-dontwarn com.google.protobuf.**
