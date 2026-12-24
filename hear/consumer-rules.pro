# The engine calls these from its own code. What reports to its makers is not among them.
-keep class !ai.onnxruntime.telemetry.**,!ai.onnxruntime.TelemetryInitializer,ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.telemetry.**
