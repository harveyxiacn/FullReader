package android.util

/**
 * Test-only no-op shadow of `android.util.Log`. pdfbox-android calls it during
 * static init (e.g. [com.tom_roush.pdfbox.pdmodel.font.FontMappers]), and the
 * mockable android jar would throw "not mocked" — so this class shadows it on
 * the JVM unit-test classpath. Every public API is a no-op.
 */
object Log {
    @JvmStatic fun d(tag: String, msg: String): Int = 0
    @JvmStatic fun d(tag: String, msg: String, tr: Throwable): Int = 0
    @JvmStatic fun e(tag: String, msg: String): Int = 0
    @JvmStatic fun e(tag: String, msg: String, tr: Throwable): Int = 0
    @JvmStatic fun i(tag: String, msg: String): Int = 0
    @JvmStatic fun i(tag: String, msg: String, tr: Throwable): Int = 0
    @JvmStatic fun v(tag: String, msg: String): Int = 0
    @JvmStatic fun v(tag: String, msg: String, tr: Throwable): Int = 0
    @JvmStatic fun w(tag: String, msg: String): Int = 0
    @JvmStatic fun w(tag: String, msg: String, tr: Throwable): Int = 0
    @JvmStatic fun w(tag: String, tr: Throwable): Int = 0
    @JvmStatic fun wtf(tag: String, msg: String): Int = 0
    @JvmStatic fun wtf(tag: String, msg: String, tr: Throwable): Int = 0
    @JvmStatic fun wtf(tag: String, tr: Throwable): Int = 0
    @JvmStatic fun getStackTraceString(tr: Throwable): String = ""
    @JvmStatic fun println(priority: Int, tag: String, msg: String): Int = 0
    @JvmStatic fun isLoggable(tag: String, level: Int): Boolean = false
}
