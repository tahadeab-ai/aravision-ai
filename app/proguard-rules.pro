-keepclasseswithmembernames,includedescriptorclasses class org.opencv.** { native <methods>; }
-keep class org.opencv.core.Mat { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class ai.tahadeab.aravision.core.database.LibraryDb_Impl { *; }
-keep,allowoptimization class ai.tahadeab.aravision.Hilt_VisionApp { *; }
# PDFBox copies compressed image streams verbatim. PdfRenderer handles previews.
# The optional JPX codec is checked reflectively and is not used for structural edits.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

-keep class ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector { native <methods>; }

-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# JNI entry points for the opt-in local encoder.
-keep class ai.onnxruntime.** { *; }
