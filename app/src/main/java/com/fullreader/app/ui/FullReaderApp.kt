package com.fullreader.app.ui

import android.app.Activity
import androidx.compose.ui.res.stringResource
import com.fullreader.app.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fullreader.app.ui.reader.ReaderScreen
import com.fullreader.app.ui.screens.BookshelfScreen
import com.fullreader.app.ui.screens.SettingsScreen
import com.fullreader.app.ui.screens.VoiceImportDialogs
import com.fullreader.app.ui.settings.SettingsStore
import com.fullreader.app.ui.theme.FullReaderTheme
import com.fullreader.app.ui.theme.ReaderThemes

object Routes {
    const val Bookshelf = "bookshelf"
    const val Settings = "settings"
    const val Reader = "reader"
}

private val IMPORT_MIME_TYPES = arrayOf(
    "text/plain",
    "application/epub+zip",
    "application/pdf",
    "application/x-mobipocket-ebook",
    "application/octet-stream",
)

/**
 * App root: bottom navigation + NavHost + import / permission plumbing.
 *
 * Wraps its content in a nested [FullReaderTheme] driven by the *actual*
 * reader settings (the outer `FullReaderTheme { ... }` call in
 * [com.fullreader.app.MainActivity] only has the default paper palette to
 * hand, since the view model — and therefore the real settings — is created
 * inside its content lambda). This is what makes the reading theme apply to
 * the whole app: switch to 夜间 and the bookshelf, settings and system chrome
 * darken along with the reader, instead of only the page itself going black.
 */
@Composable
fun FullReaderApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val books by viewModel.books.collectAsStateWithLifecycle()
    val toast by viewModel.toast.collectAsStateWithLifecycle()
    val readerSettings by viewModel.readerSettings.collectAsStateWithLifecycle(
        initialValue = SettingsStore.ReaderSettings(),
    )
    val palette = ReaderThemes.of(readerSettings.theme)
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Import books via the system document picker.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) viewModel.importUris(uris) }

    // Import a book opened from another app (ACTION_VIEW).
    val activity = context as? Activity
    LaunchedEffect(Unit) {
        val intent = activity?.intent
        if (intent != null && (intent.data != null || intent.clipData != null)) {
            viewModel.importIntent(intent)
            intent.data = null
            intent.clipData = null
        }
    }

    // One-shot messages from the view model, surfaced as a Snackbar — a Toast would be
    // invisible while the reader is in immersive fullscreen.
    LaunchedEffect(toast) {
        toast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeToast()
        }
    }

    FullReaderTheme(readerPalette = palette) {
        VoiceImportDialogs(viewModel, books) { book ->
            navController.navigate("${Routes.Reader}/${book.id}?listen=true") { launchSingleTop = true }
        }
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val showBottomNav = currentRoute == Routes.Bookshelf || currentRoute == Routes.Settings

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomNav) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentRoute == Routes.Bookshelf,
                            onClick = {
                                navController.navigate(Routes.Bookshelf) {
                                    popUpTo(Routes.Bookshelf) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = null) },
                            label = { Text(stringResource(R.string.bookshelf)) },
                        )
                        NavigationBarItem(
                            selected = currentRoute == Routes.Settings,
                            onClick = {
                                navController.navigate(Routes.Settings) {
                                    popUpTo(Routes.Bookshelf) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                            label = { Text(stringResource(R.string.settings)) },
                        )
                    }
                }
            },
        ) { padding ->
            // Padding is applied per-destination (not on the NavHost itself) so the reader
            // route stays full-bleed under the system bars while bookshelf/settings still
            // clear the bottom navigation bar.
            NavHost(
                navController = navController,
                startDestination = Routes.Bookshelf,
            ) {
                composable(Routes.Bookshelf) {
                    Box(Modifier.padding(padding).fillMaxSize()) {
                        BookshelfScreen(
                            viewModel = viewModel,
                            onOpenBook = { book -> navController.navigate("${Routes.Reader}/${book.id}") },
                            onListenBook = { book -> navController.navigate("${Routes.Reader}/${book.id}?listen=true") },
                            onImport = { importLauncher.launch(IMPORT_MIME_TYPES) },
                        )
                    }
                }
                composable(Routes.Settings) {
                    Box(Modifier.padding(padding).fillMaxSize()) {
                        SettingsScreen(viewModel)
                    }
                }
                composable(
                    route = "${Routes.Reader}/{bookId}?listen={listen}",
                    arguments = listOf(
                        navArgument("bookId") { type = NavType.StringType },
                        navArgument("listen") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { entry ->
                    val bookId = entry.arguments?.getString("bookId")
                    val book = books.firstOrNull { it.id == bookId }
                    if (book != null) {
                        ReaderScreen(book, viewModel, onBack = { navController.popBackStack() },
                            listenOnOpen = entry.arguments?.getBoolean("listen") == true)
                    } else {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    }
                }
            }
        }
    }
}
