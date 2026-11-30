# Conservative: only remove unused code. No renaming, no optimization (the app is called from JS and JNI by name).
-dontobfuscate
-dontoptimize
-keep class com.sanasoftware.zamangames.** { *; }
-keep class com.swordfish.libretrodroid.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-dontwarn kotlinx.coroutines.**
