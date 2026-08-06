package com.fullreader.app.data.format

import android.content.res.AssetManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

/**
 * Points pdfbox-android's Android-only resource loader at the JVM classpath so
 * [PdfParser.PdfBoxExtractor] can run in plain JVM unit tests.
 *
 * The pdfbox AAR assets are copied onto the test classpath by the Gradle task
 * `preparePdfboxTestAssets`, and [AssetManager] (a test-source shadow of the
 * final android class) serves them via classpath lookups. [available] reports
 * whether a probe `open()` actually resolves a bundled font metric, so tests
 * can skip gracefully when the plumbing is missing.
 */
object PdfboxTestSupport {

    @Volatile private var state: Boolean? = null

    val available: Boolean
        get() {
            if (state == null) state = tryInit()
            return state!!
        }

    private fun tryInit(): Boolean {
        return try {
            val field = PDFBoxResourceLoader::class.java.getDeclaredField("ASSET_MANAGER")
            field.isAccessible = true
            field.set(null, AssetManager())
            // Probe: can open() actually serve a bundled font metric?
            AssetManager().open("com/tom_roush/pdfbox/resources/afm/Helvetica.afm")
                ?.close()
                ?: return false
            true
        } catch (_: Throwable) {
            false
        }
    }
}
