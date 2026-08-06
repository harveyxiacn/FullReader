package com.fullreader.app.data

import android.content.Context
import android.util.Log
import com.fullreader.app.data.books.BookRepository
import com.fullreader.app.data.books.FileBookRepository

/**
 * Simple manual dependency container (kept light on purpose — no DI framework).
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    /** Book library: metadata, cover, progress, bookmarks. */
    val bookRepository: BookRepository by lazy {
        FileBookRepository(appContext).also {
            Log.d("AppContainer", "BookRepository initialized")
        }
    }
}
