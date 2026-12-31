# Keep line numbers so release crash reports are readable without shipping source names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The tutor runtime's classes are read and created from native code by name.
-keep class com.google.ai.edge.litertlm.** { *; }

# So are the speech runtime's: its native code reads configuration fields and builds results by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
