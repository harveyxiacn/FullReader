package com.fullreader.app

import android.app.Application
import com.fullreader.app.data.AppContainer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class FullReaderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        PDFBoxResourceLoader.init(this)
    }
}
