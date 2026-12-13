# ---------------------------------------------------------------------------
# R8 / ProGuard configuration.
#
# The book parsers are the risky part: epublib drives its XML layer through
# reflection (xmlpull factory lookup by class name) and pdfbox-android loads
# font metrics and CMaps by resource path, so neither survives aggressive
# renaming or class removal. Everything else in the app is ordinary Kotlin and
# is safe to shrink.
# ---------------------------------------------------------------------------

# --- EPUB (epublib + its xmlpull/kxml2 backend) ---
-keep class nl.siegmann.epublib.** { *; }
-dontwarn nl.siegmann.epublib.**
-keep class org.xmlpull.** { *; }
-keep class org.kxml2.** { *; }
-dontwarn org.xmlpull.**

# --- PDF (pdfbox-android) ---
# Reflective font/CMap loading plus a large surface of optional codecs.
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn javax.imageio.**
-dontwarn java.awt.**
-dontwarn javax.xml.bind.**

# --- HTML (jsoup) ---
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# --- Our own model types are (de)serialized by name through org.json ---
-keepclassmembers class com.fullreader.app.data.books.** {
    <init>(...);
    *** get*();
}

# --- Kotlin / coroutines housekeeping ---
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlin.Metadata { *; }

# --- Keep the foreground service and its intent contract reachable by name ---
-keep class com.fullreader.app.tts.TtsReadingService { *; }

# Strip verbose logging from the shipped build.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
