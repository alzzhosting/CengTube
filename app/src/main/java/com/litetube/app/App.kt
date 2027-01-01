package com.litetube.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class App : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        NewPipe.init(DownloaderImpl(), Localization("id", "ID"), ContentCountry("ID"))
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .crossfade(true)
            .build()
}
