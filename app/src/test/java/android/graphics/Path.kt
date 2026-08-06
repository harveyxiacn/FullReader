package android.graphics

/**
 * Test-only shadow of the final, Android-only `android.graphics.Path`.
 *
 * pdfbox-android builds an outline of the page media box during text
 * extraction (`PDRectangle.toGeneralPath`), which the mockable android jar
 * would reject with "not mocked". This class shadows it on the JVM unit-test
 * classpath; every method is a no-op. Only the default constructor is used by
 * pdfbox.
 */
class Path {
    enum class FillType { WINDING, EVEN_ODD, INVERSE_WINDING, INVERSE_EVEN_ODD }
    enum class Op { DIFFERENCE, INTERSECT, UNION, XOR, REVERSE_DIFFERENCE }

    constructor() : super()
    constructor(src: Path) : super()

    fun moveTo(x: Float, y: Float) {}
    fun lineTo(x: Float, y: Float) {}
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {}
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) {}
    fun close() {}
    fun reset() {}
    fun setFillType(type: FillType) {}
    fun computeBounds(bounds: RectF, exact: Boolean) {}
    fun isEmpty(): Boolean = false
    fun isRect(rect: RectF): Boolean = false
    fun transform(matrix: Matrix) {}
    fun op(path: Path, op: Op): Boolean = false
    fun op(p1: Path, p2: Path, op: Op): Boolean = false
    fun addPath(src: Path) {}
}
