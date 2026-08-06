package com.fullreader.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fullreader.app.data.books.Book
import com.fullreader.app.data.books.BookFormat
import com.fullreader.app.ui.theme.Paper
import java.io.File

/**
 * Book cover: the parsed cover image when the format carries one (epub),
 * else a typographic spine on a per-book deterministic color.
 */
@Composable
fun BookCover(book: Book, coverFile: File?, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier = modifier
            .aspectRatio(0.72f)
            .clip(shape)
            .background(coverColor(book.id))
    ) {
        if (coverFile?.exists() == true) {
            AsyncImage(
                model = coverFile,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            TypographicCover(book)
        }
    }
}

@Composable
private fun TypographicCover(book: Book) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Paper,
                textAlign = TextAlign.Center,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 24.sp,
            )
            Text(
                text = book.author.ifBlank { "佚名" },
                style = MaterialTheme.typography.labelMedium,
                color = Paper.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FormatBadge(
            format = book.format,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp),
        )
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

/** Deterministic warm cover tint derived from the book id. */
private fun coverColor(id: String): Color {
    val palette = listOf(
        Color(0xFF92400E), Color(0xFF9A3412), Color(0xFF7C2D12), Color(0xFF854D0E),
        Color(0xFF713F12), Color(0xFF78350F), Color(0xFF6B4410), Color(0xFF8B5A2B),
    )
    var h = 0
    for (c in id) h = (h * 31 + c.code) % palette.size
    return palette[(h + palette.size) % palette.size]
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
                .background(active)
        )
    }
}
