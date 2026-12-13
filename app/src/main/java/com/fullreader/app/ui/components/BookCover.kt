package com.fullreader.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fullreader.app.R
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookFormat
import java.io.File

/**
 * Book cover: the parsed cover image when the format carries one (epub/mobi),
 * else a small illustrated jacket. Its palette and landscape are derived
 * from a stable hash of the title so that neighbouring books on the shelf
 * stay visually distinct even without real cover art.
 *
 * @param compact use a tighter title size, for the small covers shown in the
 * list layout / continue-reading card rather than the grid.
 */
@Composable
fun BookCover(
    book: Book,
    coverFile: File?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier = modifier
            .aspectRatio(0.72f)
            .shadow(elevation = if (compact) 2.dp else 5.dp, shape = shape, clip = false)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        var failed by remember(book.id, coverFile) { mutableStateOf(false) }
        if (!failed && (book.isSample || coverFile != null)) {
            AsyncImage(
                model = if (book.isSample) R.drawable.rain_cover else coverFile,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            TypographicCover(book, compact = compact)
        }
        // A thin inner border reads as the edge of a bound cover rather than a flat swatch.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(width = 0.6.dp, color = Color.White.copy(alpha = 0.16f), shape = shape),
        )
    }
}

@Composable
private fun TypographicCover(book: Book, compact: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize().coverLandscape(book.title, compact)) {
        val w = maxWidth
        // Scale the lettering with the physical cover, like a printed jacket.
        // The accessible title outside the jacket follows the system font size.
        val title = book.title.trim()
        val em = when (title.length) {
            in 1..4 -> .174f
            5 -> .151f
            6 -> .13f
            in 7..12 -> .125f
            else -> .112f
        }
        // Keep long Latin words intact, particularly hyphenated filenames.
        val size = if (title.length > 10 && title.all { it.code < 128 }) em.coerceAtMost(.099f) else em
        val point = with(LocalDensity.current) { (w * size).toSp() }
        val author = book.author.takeIf { it.isNotBlank() && it != "佚名" }
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.51f)
                .padding(start = w * .108f, end = w * .074f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = point,
                lineHeight = point * 1.34f,
                color = Color(0xfffff4d9),
                textAlign = TextAlign.Center,
                maxLines = if (compact || author != null) 2 else 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
            )
            if (!compact && author != null) {
                Text(
                    text = author, fontFamily = FontFamily.Serif,
                    fontSize = with(LocalDensity.current) { (w * .09f).toSp() },
                    lineHeight = point, color = Color.White.copy(alpha = .82f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (!compact) {
            Text(
                if (book.format == BookFormat.UNKNOWN) "其他" else book.format.name,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = w * .11f, bottom = w * .075f),
                fontSize = with(LocalDensity.current) { (w * .083f).toSp() },
                fontWeight = FontWeight.Medium, letterSpacing = .12.sp,
                color = Color.White.copy(alpha = .82f),
            )
        }
    }
}

@Composable
fun FormatBadge(format: BookFormat, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(Color(0x99FFFFFF), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(
            text = when (format) {
                BookFormat.TXT -> "TXT"
                BookFormat.EPUB -> "EPUB"
                BookFormat.MOBI -> "MOBI"
                BookFormat.PDF -> "PDF"
                BookFormat.AZW3 -> "AZW3"
                else -> "?"
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF431407),
        )
    }
}

/** Thin linear reading-progress indicator (0..1). */
@Composable
fun ReadingProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val active = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.primaryContainer
    Box(modifier = modifier.height(4.dp).background(track)) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(4.dp)
                .background(active),
        )
    }
}
