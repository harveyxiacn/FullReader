package android.content.res

import java.io.InputStream

/**
 * Test-only shadow of the final, Android-only `android.content.res.AssetManager`.
 *
 * In JVM unit tests this source-set class shadows the (mockable) android.jar
 * class — source declarations win over classpath ones — so pdfbox-android's
 * [com.tom_roush.pdfbox.android.PDFBoxResourceLoader] can resolve its font
 * metrics / CMap assets straight from the test classpath. Those assets are
 * copied there by the `preparePdfboxTestAssets` Gradle task.
 */
class AssetManager {
    fun open(name: String): InputStream? =
        javaClass.classLoader?.getResourceAsStream(name)
}
