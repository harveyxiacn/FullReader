package com.fullreader.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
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

/** App root: bottom navigation + NavHost + import / permission plumbing. */
@Composable
fun FullReaderApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val books by viewModel.books.collectAsStateWithLifecycle()
    val toast by viewModel.toast.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Import books via the system document picker.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) viewModel.importUris(uris) }

    // Android 13+: notifications permission for the reading-aloud foreground service.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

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

    // One-shot toasts from the view model.
    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomNav = currentRoute == Routes.Bookshelf || currentRoute == Routes.Settings

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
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
                        label = { Text("书架") },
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
                        label = { Text("设置") },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.Bookshelf,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.Bookshelf) {
                BookshelfScreen(
                    viewModel = viewModel,
                    onOpenBook = { book -> navController.navigate("${Routes.Reader}/${book.id}") },
                    onImport = { importLauncher.launch(IMPORT_MIME_TYPES) },
                )
            }
            composable(Routes.Settings) {
                SettingsScreen(viewModel)
            }
            composable(
                route = "${Routes.Reader}/{bookId}",
                arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
            ) { entry ->
                val bookId = entry.arguments?.getString("bookId")
                val book = books.firstOrNull { it.id == bookId }
                if (book != null) {
                    ReaderScreen(book, viewModel, onBack = { navController.popBackStack() })
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }
        }
    }
}
